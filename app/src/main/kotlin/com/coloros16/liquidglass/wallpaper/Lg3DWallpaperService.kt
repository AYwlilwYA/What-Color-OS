package com.coloros16.liquidglass.wallpaper

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder
import com.coloros16.liquidglass.App
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.CameraOrientation
import com.coloros16.liquidglass.engine.WallpaperMix
import com.coloros16.liquidglass.engine.WallpaperRoute
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.engine.LunarDate
import com.coloros16.liquidglass.engine.MoonLandingSession
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneDriver
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.MoonScenePhrase
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.SceneCameraDriver
import com.coloros16.liquidglass.engine.SceneDriver
import com.coloros16.liquidglass.engine.SceneModeResolver
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.log.Lg
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 3D 相机壁纸服务：EGL/GLES 真三维渲染，相机视角由可配置曲线驱动。
 */
class Lg3DWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = SceneEngine()

    private companion object {
        /** 场景模式帧间隔（毫秒）：过渡期约 30fps，收敛后停帧。 */
        const val SCENE_FRAME_MS = 33L

        const val COMMAND_GOING_TO_SLEEP = "android.wallpaper.goingtosleep"
        const val COMMAND_WAKING_UP = "android.wallpaper.wakingup"
        const val COMMAND_KEYGUARD_GOING_AWAY = "android.wallpaper.keyguardgoingaway"
        const val COMMAND_LAND = "action_land"
        const val EXTRA_POSITION = "position"
        const val ACTION_LAND_CHANGE = "miui.miwallpaper.action.LAND_CHANGE"

        /** 桌面页落定判据：偏移与整页的相对偏差上限。 */
        const val LAND_SETTLE_EPS = 0.02f

        /** 锁屏落地点跨引擎共享：系统与锁屏两个引擎必须发布同一个下标。 */
        private val moonLandingSession = MoonLandingSession()
    }

    private inner class SceneEngine : Engine() {

        private val thread = HandlerThread("lg3d-wallpaper")
        private lateinit var handler: Handler
        private var choreographer: Choreographer? = null

        private var eglDisplay: EGLDisplay? = null
        private var eglContext: EGLContext? = null
        private var eglSurface: EGLSurface? = null
        private var renderer: Gl3DSceneRenderer? = null

        private var surfaceReady = false
        private var visible = false
        private var loopRunning = false

        private var accumulatedMs = 0L
        private var resumeAnchorMs = 0L
        private var lastRenderMs = 0L
        private var configDirty = true
        private var offsetX = 0.5f
        private var offsetStep = 0f
        private var pendingOffsetApply = false
        private var shiftCurrent = 0f
        private var shiftFrom = 0f
        private var shiftTarget = 0f
        private var shiftStartMs = 0L
        private var shiftActive = false
        private var shiftFrameCount = 0
        private var config: WallpaperSettings.Scene3D = WallpaperSettings.defaults3D()
        private var lastCurveId: String? = null
        private var lastCustom: String? = null
        private var firstFrameLogged = false

        private var driver: SceneDriver = SceneCameraDriver()
        private val moonLight = FloatArray(3)
        private val moonPose = MoonSceneLanding.Pose()
        private val satelliteWorldPos = FloatArray(3)
        private var sceneActive = false
        private var photoSources: AodWallpaperImages? = null
        private val photoMix = WallpaperMix()

        private fun readPhotos(): AodWallpaperImages? {
            val prefs = Prefs.read(this@Lg3DWallpaperService)
            if (prefs.getString(WallpaperRoute.KEY, "") != WallpaperRoute.STATIC) return null
            val raw = prefs.getString(AodWallpaperImages.KEY, "").orEmpty()
            val photo = com.coloros16.liquidglass.config.EffectConfigStore.read(prefs).aodPhoto
            return AodWallpaperImages.parse(raw).resolve(photo)
        }

        private fun bindPhotos(target: Gl3DSceneRenderer, images: AodWallpaperImages) {
            handler.removeCallbacks(lockSettle)
            lockSettlePending = false
            shiftActive = false
            sceneActive = false
            photoSources = images
            photoMix.set(sceneTarget() == SceneState.HOME, SystemClock.elapsedRealtime(), snap = true)
            target.loadPhotos(this@Lg3DWallpaperService, images)
        }

        private var ambient = false
        private val unlockWindow = SceneModeResolver.UnlockWindow()
        private val verifyUnlock = Runnable {
            unlockWindow.clear()
            if (!ambient && keyguardLocked()) {
                Lg.i(WallpaperSettings.TAG, "3d scene unlock cancelled")
                refreshSceneState()
            }
        }

        private fun scheduleSceneCheck(callback: Runnable, delayMs: Long) {
            handler.removeCallbacks(callback)
            handler.postDelayed(callback, delayMs)
        }

        private fun beginUnlock() {
            ambient = false
            val now = SystemClock.uptimeMillis()
            unlockWindow.begin(now)
            scheduleSceneCheck(verifyUnlock, unlockWindow.remaining(now))
        }

        private fun beginSleep() {
            ambient = true
            unlockWindow.clear()
            handler.removeCallbacks(verifyUnlock)
        }

        private fun sceneTarget(locked: Boolean = keyguardLocked()): SceneState {
            val next = unlockWindow.target(ambient, locked, SystemClock.uptimeMillis())
            if (!locked) handler.removeCallbacks(verifyUnlock)
            return next
        }

        private var lastSceneFrameMs = 0L
        private var lockSettlePending = false
        private var lockWaitAt = 0L
        private var sceneStateLogged: SceneState? = null
        private var screenReceiver: BroadcastReceiver? = null
        private var landReceiver: BroadcastReceiver? = null
        private var homeLanding = MoonSceneLanding.HOME_DEFAULT_INDEX

        private val lockSettle = Runnable {
            lockSettlePending = false
            if (!sceneActive) return@Runnable
            val next = sceneTarget()
            applySceneState(next, snap = false)
        }

        private val updateConfig = Runnable {
            configDirty = true
            if (visible && surfaceReady) {
                if (!loopRunning) Lg.i(WallpaperSettings.TAG, "3d resume reason=config")
                startLoopOnThread()
            }
        }

        private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("wallpaper_3d_") ||
                key == AodWallpaperImages.KEY || key == Prefs.KEY_EFFECT_CONFIG) {
                handler.removeCallbacks(updateConfig)
                handler.post(updateConfig)
            }
        }

        private val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!loopRunning) return
                val now = SystemClock.elapsedRealtime()
                val interval = if (sceneActive || photoSources != null) SCENE_FRAME_MS else if (lastCurveId == "still") 90L else 33L
                if (configDirty || photoSources != null || now - lastRenderMs >= interval) {
                    lastRenderMs = now
                    renderFrame(now)
                }
                if (photoSources != null && !photoMix.moving(now)) {
                    loopRunning = false
                    Lg.i(WallpaperSettings.TAG, "photo settled homeWeight=${photoMix.value(now)}")
                    return
                }
                if (sceneActive && !driver.needsFrame() && !lockSettlePending && !shiftActive) {
                    loopRunning = false
                    Lg.i(WallpaperSettings.TAG, "3d scene settled, frames parked state=${driver.state}")
                    return
                }
                choreographer?.postFrameCallback(this)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            thread.start()
            handler = Handler(thread.looper)
            Prefs.read(this@Lg3DWallpaperService).registerOnSharedPreferenceChangeListener(prefsListener)
            registerScreenState()
            registerLandChange()
            Lg.i(WallpaperSettings.TAG, "3d wallpaper engine created")
        }

        override fun onDestroy() {
            unregisterScreenState()
            unregisterLandChange()
            Prefs.read(this@Lg3DWallpaperService).unregisterOnSharedPreferenceChangeListener(prefsListener)
            handler.removeCallbacks(lockSettle)
            handler.removeCallbacks(verifyUnlock)
            handler.removeCallbacks(updateConfig)
            handler.post {
                stopLoopOnThread()
                destroyEgl()
                renderer?.release()
                renderer = null
                surfaceReady = false
                choreographer?.removeFrameCallback(frameCallback)
                choreographer = null
            }
            thread.quitSafely()
            super.onDestroy()
            Lg.i(WallpaperSettings.TAG, "3d wallpaper engine destroyed")
        }

        /**
         * 屏幕与解锁事件：只作为三态判定的输入，不排任何周期任务。
         *
         * 注册前先摘掉本引擎上一次的接收器，避免同一引擎重建时堆叠。
         */
        private fun registerScreenState() {
            unregisterScreenState()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val action = intent?.action ?: return
                    handler.post {
                        when (action) {
                            Intent.ACTION_SCREEN_OFF -> beginSleep()
                            Intent.ACTION_SCREEN_ON -> ambient = false
                            Intent.ACTION_USER_PRESENT -> beginUnlock()
                        }
                        refreshSceneState()
                    }
                }
            }
            screenReceiver = receiver
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            try {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    registerReceiver(receiver, filter)
                }
            } catch (t: Throwable) {
                screenReceiver = null
                Lg.w(WallpaperSettings.TAG, "3d screen receiver register failed", t)
            }
        }

        private fun unregisterScreenState() {
            val receiver = screenReceiver ?: return
            screenReceiver = null
            try {
                unregisterReceiver(receiver)
            } catch (t: Throwable) {
                Lg.w(WallpaperSettings.TAG, "3d screen receiver unregister failed", t)
            }
        }

        /**
         * 桌面落地点变更广播：与壁纸命令同源，收到后按位置换桌面月球落点。
         *
         * 广播来自桌面进程，需允许跨应用接收。
         */
        private fun registerLandChange() {
            unregisterLandChange()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action != ACTION_LAND_CHANGE) return
                    val position = intent.getIntExtra(EXTRA_POSITION, MoonSceneLanding.HOME_DEFAULT_INDEX)
                    handler.post { applyHomeLanding(position, "broadcast") }
                }
            }
            landReceiver = receiver
            val filter = IntentFilter(ACTION_LAND_CHANGE)
            try {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    registerReceiver(receiver, filter)
                }
            } catch (t: Throwable) {
                landReceiver = null
                Lg.w(WallpaperSettings.TAG, "3d land receiver register failed", t)
            }
        }

        private fun unregisterLandChange() {
            val receiver = landReceiver ?: return
            landReceiver = null
            try {
                unregisterReceiver(receiver)
            } catch (t: Throwable) {
                Lg.w(WallpaperSettings.TAG, "3d land receiver unregister failed", t)
            }
        }

        /** 桌面落地点变更：先记下位置，驱动就绪后按当前三态即时换位姿或暂存。 */
        private fun applyHomeLanding(position: Int, source: String) {
            homeLanding = position
            if (!sceneActive) return
            val moon = driver as? MoonSceneDriver ?: return
            val changed = moon.setHomeLanding(position)
            Lg.i(
                WallpaperSettings.TAG,
                "3d moon land source=$source position=$position changed=$changed",
            )
            if (changed) {
                publishMoonLanding(SceneState.HOME)
                armSceneFrames()
            }
        }

        /** 把当前月球落地点写到框架侧，供 AOD 蒙层在交接边内取同一颗月球。 */
        private fun publishMoonLanding(state: SceneState) {
            val moon = driver as? MoonSceneDriver ?: return
            val index = when (state) {
                SceneState.AOD -> moon.pendingLockLandingIndex()
                SceneState.LOCK -> moon.landingIndex()
                SceneState.HOME -> moon.homeLandingIndex()
            }
            if (index < 0) return
            val key = if (state == SceneState.HOME) Prefs.KEY_MOON_HOME_LANDING else Prefs.KEY_MOON_LOCK_LANDING
            val svc = App.serviceRef ?: run {
                Lg.i(
                    WallpaperSettings.TAG,
                    "3d moon landing publish skipped: no framework service state=$state",
                )
                return
            }
            runCatching { Prefs.remote(svc).edit().putInt(key, index).apply() }
                .onFailure { Lg.w(WallpaperSettings.TAG, "3d moon landing publish failed state=$state", it) }
            Lg.i(WallpaperSettings.TAG, "3d moon landing publish state=$state $key=$index")
        }

        private fun keyguardLocked(): Boolean = try {
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
        } catch (t: Throwable) {
            Lg.w(WallpaperSettings.TAG, "3d keyguard state read failed", t)
            false
        }

        /**
         * 框架壁纸命令：息屏与唤醒由此下发，是三态判定的事件源。
         *
         * 息屏标志优先于锁屏状态，因为息屏时锁屏仍报已锁。
         */
        override fun onCommand(
            action: String?,
            x: Int,
            y: Int,
            z: Int,
            extras: Bundle?,
            resultRequested: Boolean,
        ): Bundle? {
            when (action) {
                COMMAND_GOING_TO_SLEEP -> handler.post {
                    beginSleep()
                    Lg.i(WallpaperSettings.TAG, "3d cmd=sleep")
                    refreshSceneState()
                }
                COMMAND_WAKING_UP -> handler.post {
                    ambient = false
                    Lg.i(WallpaperSettings.TAG, "3d cmd=wake")
                    refreshSceneState()
                }
                COMMAND_KEYGUARD_GOING_AWAY -> handler.post {
                    beginUnlock()
                    Lg.i(WallpaperSettings.TAG, "3d cmd=keyguard-away")
                    if (lockSettlePending) {
                        lockSettlePending = false
                        handler.removeCallbacks(lockSettle)
                    }
                    if (photoSources != null) refreshSceneState()
                    else applySceneState(SceneState.HOME, snap = false)
                }
                COMMAND_LAND -> {
                    val position = extras?.getInt(EXTRA_POSITION, MoonSceneLanding.HOME_DEFAULT_INDEX)
                        ?: MoonSceneLanding.HOME_DEFAULT_INDEX
                    handler.post { applyHomeLanding(position, "cmd") }
                }
                else -> if (action != null) {
                    Lg.i(WallpaperSettings.TAG, "3d cmd=$action extras=${extras?.keySet()?.toList()}")
                }
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            handler.post {
                if (isVisible && !visible) advanceHiddenScene()
                visible = isVisible
                if (isVisible) {
                    refreshSceneState()
                    if (surfaceReady) startLoopOnThread()
                } else {
                    stopLoopOnThread()
                }
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            handler.post {
                surfaceReady = false
                destroyEgl()
                val frame = holder.surfaceFrame
                val width = frame.width().coerceAtLeast(1)
                val height = frame.height().coerceAtLeast(1)
                val ok = try {
                    createEgl(holder, width, height)
                } catch (t: Throwable) {
                    Lg.e(WallpaperSettings.TAG, "3d egl setup threw", t)
                    destroyEgl()
                    false
                }
                if (ok) {
                    val sceneRenderer = Gl3DSceneRenderer(this@Lg3DWallpaperService.assets)
                    try {
                        sceneRenderer.onSurfaceChanged(width, height)
                        config = WallpaperSettings.read3D(this@Lg3DWallpaperService)
                        renderer = sceneRenderer
                        sceneActive = false
                        photoSources = null
                        val photos = readPhotos()
                        if (photos != null) bindPhotos(sceneRenderer, photos)
                        else {
                            sceneRenderer.onSurfaceCreated()
                            applySceneConfig(sceneRenderer)
                        }
                    } catch (t: Throwable) {
                        Lg.e(WallpaperSettings.TAG, "3d renderer init failed", t)
                        sceneRenderer.release()
                        renderer = null
                    }
                    surfaceReady = true
                    firstFrameLogged = false
                    if (visible) startLoopOnThread()
                }
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            handler.post {
                renderer?.onSurfaceChanged(width.coerceAtLeast(1), height.coerceAtLeast(1))
                if (surfaceReady && visible) startLoopOnThread()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            handler.post {
                stopLoopOnThread()
                surfaceReady = false
                renderer?.release()
                renderer = null
                destroyEgl()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            offsetX = xOffset
            if (xOffsetStep != offsetStep) {
                offsetStep = xOffsetStep
                Lg.i(WallpaperSettings.TAG, "3d offset step=$offsetStep")
            }
            if (!sceneActive || !this::handler.isInitialized) {
                pendingOffsetApply = true
                return
            }
            handler.post {
                pendingOffsetApply = false
                beginShiftAnimation()
                applyLandingFromOffset()
            }
        }

        /**
         * 桌面页落定后按页序换月球落地点：偏移恰好落在整页时才算落定，滑动中不动。
         *
         * 页序即落地点下标，越界由驱动夹紧到表内。
         */
        private fun applyLandingFromOffset() {
            val step = offsetStep
            if (step <= 0f) return
            val raw = offsetX / step
            val page = raw.roundToInt()
            if (abs(raw - page) > LAND_SETTLE_EPS) return
            applyHomeLanding(page, "offset")
        }

        /** 桌面页偏移变化：从当前镜头位移缓动到新目标，只在桌面态生效。 */
        private fun beginShiftAnimation() {
            if (!sceneActive || driver.state != SceneState.HOME) return
            val target = MoonSceneCamera.projectionShiftX(offsetX)
            if (!shiftActive && target == shiftTarget) return
            val wasActive = shiftActive
            shiftFrom = shiftCurrent
            shiftTarget = target
            shiftStartMs = SystemClock.elapsedRealtime()
            shiftActive = true
            if (!wasActive) {
                shiftFrameCount = 0
                Lg.i(WallpaperSettings.TAG, "3d shift start from=$shiftFrom to=$target")
            }
            armSceneFrames()
        }

        /**
         * 按配置切场景模式或曲线模式：场景模式给远面并按当前三态就位。
         */
        private fun applySceneConfig(target: Gl3DSceneRenderer) {
            lockSettlePending = false
            lockWaitAt = 0L
            handler.removeCallbacks(lockSettle)
            if (!WallpaperSettings.validScene(config.sceneId)) {
                sceneActive = false
                target.setCamera(config.camera)
                Lg.i(WallpaperSettings.TAG, "3d mode=curve id=${config.curveId}")
                return
            }
            sceneActive = true
            val kind = WallpaperSettings.sceneKind(config.sceneId)
            val body = kind.isBody
            driver = if (body) MoonSceneDriver(session = moonLandingSession) else SceneCameraDriver()
            target.setSceneKind(kind)
            target.setSceneCamera(driver.farPlane())
            (driver as? MoonSceneDriver)?.setHomeLanding(homeLanding)
            if (kind == Scene3DKind.MOON) {
                val day = LunarDate.dayOf(LocalDate.now())
                MoonScenePhrase.phaseLightDirection(day, moonLight)
                (driver as? MoonSceneDriver)?.setAodLight(moonLight[0], moonLight[1], moonLight[2])
                Lg.i(
                    WallpaperSettings.TAG,
                    "3d moon lunar-day=$day phase=${MoonScenePhrase.phaseOfLunarDay(day)} " +
                        "lit=${MoonScenePhrase.illuminatedFraction(day)} light=${moonLight.toList()}",
                )
            } else if (body) {
                com.coloros16.liquidglass.engine.AodBodyScene.planetLight(moonLight)
                (driver as? MoonSceneDriver)?.setAodLight(moonLight[0], moonLight[1], moonLight[2])
            }
            driver.reset(sceneTarget())
            publishMoonLanding(driver.state)
            lastSceneFrameMs = SystemClock.elapsedRealtime()
            pushScenePose(target)
            sceneStateLogged = driver.state
            Lg.i(
                WallpaperSettings.TAG,
                "3d mode=scene id=${config.sceneId} kind=${kind.name} " +
                    "state=${driver.state} far=${driver.farPlane()}",
            )
            if (pendingOffsetApply) {
                pendingOffsetApply = false
                beginShiftAnimation()
                applyLandingFromOffset()
            }
        }

        /** 推进桌面镜头位移缓动：与系统同形的 4s 减速曲线。 */
        private fun advanceSceneShift(now: Long) {
            if (!shiftActive) return
            val t = ((now - shiftStartMs).toFloat() / MoonSceneCamera.SHIFT_MS).coerceIn(0f, 1f)
            val d = 1f - (1f - t) * (1f - t)
            shiftCurrent = shiftFrom + (shiftTarget - shiftFrom) * d
            if (t >= 1f) {
                shiftActive = false
                Lg.i(WallpaperSettings.TAG, "3d shift done x=$shiftCurrent frames=$shiftFrameCount")
            }
        }

        private fun pushScenePose(target: Gl3DSceneRenderer) {
            target.setScenePose(driver.pose())
            target.setSceneMaterial(driver.dark(), driver.rot())
            val moon = driver as? MoonSceneDriver ?: return
            val pose = moon.moonPose()
            moonPose.copyFrom(pose)
            target.setSceneMoonPose(moonPose.pos, moonPose.euler, moonPose.light)
            val satellite = moon.satellitePose()
            satelliteWorldPos[0] = moonPose.pos[0] + satellite.pos[0]
            satelliteWorldPos[1] = moonPose.pos[1] + satellite.pos[1]
            satelliteWorldPos[2] = moonPose.pos[2] + satellite.pos[2]
            target.setSceneSatellitePose(
                satelliteWorldPos,
                satellite.euler,
                satellite.scale,
                satellite.visible,
            )
        }

        /**
         * 三态变化：换目标并武装帧回调；亮屏直进锁屏时先等一拍再认。
         */
        private fun refreshSceneState() {
            if (photoSources != null) {
                photoMix.set(sceneTarget() == SceneState.HOME, SystemClock.elapsedRealtime())
                if (visible && surfaceReady) startLoopOnThread()
                return
            }
            if (!sceneActive) return
            val locked = keyguardLocked()
            val next = sceneTarget(locked)
            if (SceneModeResolver.needsLockSettle(driver.state, next, locked)) {
                if (!lockSettlePending) {
                    lockSettlePending = true
                    lockWaitAt = SystemClock.elapsedRealtime()
                    scheduleSceneCheck(lockSettle, SceneModeResolver.LOCK_SETTLE_MS)
                    Lg.i(WallpaperSettings.TAG, "3d scene lock-settle armed")
                }
                return
            }
            if (lockSettlePending) {
                lockSettlePending = false
                handler.removeCallbacks(lockSettle)
            }
            applySceneState(next, snap = false)
        }

        // 隐藏时不申请帧，重新可见或换边时一次性补齐已流逝的相机时间。
        private fun advanceHiddenScene() {
            if (!sceneActive || visible || lastSceneFrameMs == 0L) return
            val now = SystemClock.elapsedRealtime()
            if (driver.needsFrame()) driver.advance((now - lastSceneFrameMs).coerceAtLeast(0L))
            lastSceneFrameMs = now
        }

        private fun applySceneState(next: SceneState, snap: Boolean) {
            if (!sceneActive) return
            advanceHiddenScene()
            val waited = if (lockWaitAt > 0L && next != SceneState.AOD) {
                (SystemClock.elapsedRealtime() - lockWaitAt).coerceIn(0L, SceneModeResolver.LOCK_SETTLE_MS)
            } else 0L
            lockWaitAt = 0L
            if (next != SceneState.HOME) {
                shiftActive = false
                shiftCurrent = shiftTarget
            }
            val changed = driver.retarget(next, snap)
            if (changed && !snap && waited > 0L) driver.advance(waited)
            if (changed || sceneStateLogged != next) {
                sceneStateLogged = next
                Lg.i(WallpaperSettings.TAG, "3d scene state=$next snap=$snap waited=$waited visible=$visible")
                val moon = driver as? MoonSceneDriver
                if (moon != null) {
                    val pose = moon.moonTargetPose()
                    Lg.i(
                        WallpaperSettings.TAG,
                        "3d moon landing state=$next index=${moon.landingIndex()} " +
                            "pos=${pose.pos.toList()} euler=${pose.euler.toList()} light=${pose.light.toList()}",
                    )
                    Lg.i(
                        WallpaperSettings.TAG,
                        "3d moon satellite state=$next running=${moon.satelliteRunning()}",
                    )
                    if (moon.flyRunning()) {
                        val pose = driver.pose()
                        Lg.i(
                            WallpaperSettings.TAG,
                            "3d moon fly start z=${pose.z} fov=${pose.fovDeg}",
                        )
                    }
                }
            }
            if (changed) publishMoonLanding(next)
            if (changed || snap) armSceneFrames()
        }

        private fun armSceneFrames() {
            if (!surfaceReady || !visible) return
            lastSceneFrameMs = SystemClock.elapsedRealtime()
            startLoopOnThread()
        }

        private fun startLoopOnThread() {
            if (loopRunning) return
            ensureChoreographer()
            resumeAnchorMs = SystemClock.elapsedRealtime()
            lastSceneFrameMs = resumeAnchorMs
            loopRunning = true
            lastRenderMs = 0L
            configDirty = true
            choreographer?.postFrameCallback(frameCallback)
            Lg.i(WallpaperSettings.TAG, "3d loop start offset=$offsetX scene=$sceneActive")
        }

        private fun stopLoopOnThread() {
            if (!loopRunning) return
            accumulatedMs = elapsedMs()
            loopRunning = false
            choreographer?.removeFrameCallback(frameCallback)
            Lg.i(WallpaperSettings.TAG, "3d loop stop elapsed=${accumulatedMs}ms")
        }

        private fun elapsedMs(): Long =
            if (loopRunning) accumulatedMs + (SystemClock.elapsedRealtime() - resumeAnchorMs) else accumulatedMs

        private fun ensureChoreographer() {
            if (choreographer == null) choreographer = Choreographer.getInstance()
        }

        private fun renderFrame(now: Long) {
            if (!surfaceReady) return
            if (shiftActive) shiftFrameCount++
            if (configDirty) {
                configDirty = false
                val fresh = WallpaperSettings.read3D(this@Lg3DWallpaperService)
                val sceneChanged = fresh.sceneId != config.sceneId
                val curveChanged = fresh.curveId != lastCurveId || fresh.customText != lastCustom
                config = fresh
                val target = renderer
                val photos = readPhotos()
                if (target != null && photos != null) {
                    if (photoSources != photos) {
                        runCatching { bindPhotos(target, photos) }
                            .onFailure { Lg.e(WallpaperSettings.TAG, "photo switch failed", it) }
                    }
                } else if (target != null && (sceneChanged || photoSources != null)) {
                    if (photoSources != null) {
                        photoSources = null
                        target.clearPhotos()
                        target.onSurfaceCreated()
                    }
                    lastCurveId = fresh.curveId
                    lastCustom = fresh.customText
                    applySceneConfig(target)
                } else if (target != null && curveChanged && !sceneActive) {
                    lastCurveId = fresh.curveId
                    lastCustom = fresh.customText
                    target.setCamera(fresh.camera)
                    Lg.i(
                        WallpaperSettings.TAG,
                        "3d camera curve=${fresh.curveId} cycle=${fresh.cycleMs}ms speed=${fresh.speed} parallax=${fresh.parallax}",
                    )
                }
            }

            val elapsed = elapsedMs()
            val progress = CameraOrientation.cycleProgress(elapsed, config.cycleMs, config.speed)
            val scene = renderer
            if (scene != null) {
                try {
                    if (photoSources != null) {
                        scene.drawPhotos(photoMix.value(now))
                        if (!eglSwap()) Lg.w(WallpaperSettings.TAG, "photo swap failed")
                        return
                    }
                    if (sceneActive) {
                        val delta = now - lastSceneFrameMs
                        lastSceneFrameMs = now
                        val moon = driver as? MoonSceneDriver
                        val flyBefore = moon?.flyRunning() == true
                        driver.advance(delta)
                        if (flyBefore && moon?.flyRunning() == false) {
                            val pose = driver.pose()
                            Lg.i(
                                WallpaperSettings.TAG,
                                "3d moon fly done z=${pose.z} fov=${pose.fovDeg}",
                            )
                        }
                        pushScenePose(scene)
                    }
                    advanceSceneShift(now)
                    scene.setSceneShiftX(
                        if (sceneActive && driver.state == SceneState.HOME) shiftCurrent else 0f,
                    )
                    scene.draw(progress, offsetX, config.parallax, elapsed / 1000f)
                } catch (t: Throwable) {
                    Lg.e(WallpaperSettings.TAG, "3d draw failed, fallback to solid clear", t)
                    scene.release()
                    renderer = null
                    GLES20.glClearColor(0.008f, 0.012f, 0.028f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
                }
            } else {
                GLES20.glClearColor(0.008f, 0.012f, 0.028f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            }
            if (eglSwap()) {
                if (!firstFrameLogged) {
                    firstFrameLogged = true
                    Lg.i(WallpaperSettings.TAG, "3d first frame progress=$progress offset=$offsetX")
                }
            } else {
                Lg.e(WallpaperSettings.TAG, "3d eglSwapBuffers failed")
            }
        }

        private fun createEgl(holder: SurfaceHolder, width: Int, height: Int): Boolean {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) {
                Lg.e(WallpaperSettings.TAG, "3d eglGetDisplay failed")
                return false
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                Lg.e(WallpaperSettings.TAG, "3d eglInitialize failed")
                return false
            }
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, count, 0) || count[0] <= 0) {
                Lg.e(WallpaperSettings.TAG, "3d eglChooseConfig failed")
                EGL14.eglTerminate(display)
                return false
            }
            val config = configs[0] ?: return false
            val context = EGL14.eglCreateContext(
                display,
                config,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                0,
            )
            if (context == EGL14.EGL_NO_CONTEXT) {
                Lg.e(WallpaperSettings.TAG, "3d eglCreateContext failed")
                EGL14.eglTerminate(display)
                return false
            }
            val surface = EGL14.eglCreateWindowSurface(display, config, holder.surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (surface == EGL14.EGL_NO_SURFACE) {
                Lg.e(WallpaperSettings.TAG, "3d eglCreateWindowSurface failed ${width}x$height")
                EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
                return false
            }
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                Lg.e(WallpaperSettings.TAG, "3d eglMakeCurrent failed err=${EGL14.eglGetError()}")
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
                return false
            }
            eglDisplay = display
            eglContext = context
            eglSurface = surface
            GLES20.glViewport(0, 0, width, height)
            Lg.i(WallpaperSettings.TAG, "3d egl ready ${width}x$height")
            return true
        }

        private fun eglSwap(): Boolean {
            val display = eglDisplay ?: return false
            val surface = eglSurface ?: return false
            return EGL14.eglSwapBuffers(display, surface)
        }

        private fun destroyEgl() {
            val display = eglDisplay
            if (display != null) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                eglSurface?.let { EGL14.eglDestroySurface(display, it) }
                eglContext?.let { EGL14.eglDestroyContext(display, it) }
                EGL14.eglTerminate(display)
            }
            eglSurface = null
            eglContext = null
            eglDisplay = null
        }
    }
}
