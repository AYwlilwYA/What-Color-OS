package com.coloros16.liquidglass.hook

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import com.coloros16.liquidglass.config.EffectConfigStore
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.hook.aod.AodImageCache
import com.coloros16.liquidglass.engine.effect.EffectCapabilities
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectParams
import com.coloros16.liquidglass.engine.effect.EffectResolver
import com.coloros16.liquidglass.engine.effect.FlashCardSensorMotion
import com.coloros16.liquidglass.engine.effect.RasterMediaSlots
import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import com.coloros16.liquidglass.engine.effect.RasterAngleSpring
import com.coloros16.liquidglass.engine.effect.RasterGallery
import com.coloros16.liquidglass.engine.effect.RasterRotationMotion
import com.coloros16.liquidglass.engine.effect.SpringLattice
import com.coloros16.liquidglass.engine.effect.TapRipple
import com.coloros16.liquidglass.hook.aod.AodEffectOverlay
import com.coloros16.liquidglass.hook.aod.RasterMediaStore
import com.coloros16.liquidglass.hook.aod.SpecialAssetStore
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * 静态壁纸效果：把壁纸效果直接画进系统壁纸的绘制帧。
 *
 * 系统静态壁纸由 SystemUI 的 ImageWallpaper 引擎解码后 `drawFrameOnCanvas(bitmap)` 上屏，
 * 该帧同时服务锁屏与桌面。挂在这里替换绘制位图，效果才在锁屏/桌面静止态可见；
 * 舞台层只在转场与息屏绘制，静止态没有叠加窗口。
 *
 * 动态壁纸不经过本路径（拿不到像素），由壁纸自身负责，行为保持原样。
 * 构建事件驱动、单飞、按效果/强度/壁纸身份/尺寸去重，无轮询。
 */
internal object WallpaperEffectHook {

    private const val TAG = "LgWallpaperEffect"
    private const val THROTTLE_MS = 2000L
    private const val CONFIG_TTL_MS = 500L
    private const val LIQUID_STOP_DISPLACEMENT = 5e-4f
    private const val LIQUID_TAP_STOP_STRENGTH = 5e-3f
    private const val LIQUID_WARP_DIVISOR = 4
    private const val LIQUID_FRAME_MIN_MS = 33L

    /** 光栅弹簧的补帧间隔与最小重画间隔。 */
    private const val RASTER_SPRING_FRAME_MS = 16L
    private const val RASTER_FRAME_MIN_MS = 33L

    /** `CanvasEngine.getSourceFlag()` 的返回值：锁屏为 2，桌面为 1。 */
    private const val SOURCE_FLAG_LOCK = 2

    /** 锁屏壁纸独立性查询的缓存时长：壁纸切换广播会清缓存，这里只兜底。 */
    private const val LOCK_INDEPENDENT_TTL_MS = 2000L

    private class Slot(
        val id: String,
        val specialId: String?,
        val intensity: Float,
        val spIntensity: Float,
        val gyroGain: Float,
        val wallBlur: Float,
        val specialArea: String,
        val refractionGear: Int,
    )

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val worker = RuntimeWorkPolicy.executor("lg-wallpaper-effect")
    private val loading = AtomicBoolean(false)

    @Volatile private var api: XposedInterface? = null

    @Volatile private var installed = false

    @Volatile private var slotCache: Slot? = null

    @Volatile private var slotReadAt = 0L

    /** 单个壁纸引擎的成帧缓存：锁屏与桌面是两个引擎，绝不能共用一张图。 */
    private class Frame {
        var bitmap: Bitmap? = null
        var key: String = ""
    }

    private val engineFrames = java.util.WeakHashMap<Any, Frame>()

    /** 最近一次触发构建的引擎：逐帧派生图（光栅/液态/d5）回写到它自己的缓存。 */
    @Volatile private var frameOwner: WeakReference<Any>? = null

    /** 新效果帧落定时通知锁屏舞台重绘：共享壁纸下帧由舞台叠加层消费。 */
    @Volatile private var frameListener: (() -> Unit)? = null

    @Volatile private var engineRef: WeakReference<Any>? = null

    private val rasterLoading = AtomicBoolean(false)

    /** 底图连同它的代号一起存：派生帧只能按这个代号发布，不能现算当前壁纸。 */
    private class BaseEntry(val bitmap: Bitmap, val frameKey: String)

    /** 光栅逐帧底图按引擎存：锁屏与桌面引擎各一份，绝不串用。 */
    private val rasterBases = java.util.WeakHashMap<Any, BaseEntry>()

    @Volatile private var rasterMix = 1f

    @Volatile private var rasterAlpha = 0f

    @Volatile private var rasterDirection = 0f

    @Volatile private var rasterIndex = 0f

    /** 当前图集帧数：封面 + 光栅图，缺图时按两张兜底。 */
    @Volatile private var rasterGallerySize = 2

    /** 当前进度落在图集的哪两帧上。 */
    @Volatile private var rasterFrameA = 0

    @Volatile private var rasterFrameB = 1

    @Volatile private var rasterFrameAt = 0L

    @Volatile private var rasterLowQuality = false

    /** 角度弹簧：传感器角度先经它再换进度，参数同原版 RasterAnimator。 */
    private val rasterSpring = RasterAngleSpring()

    private var rasterSpringAt = 0L

    private val flashLoading = AtomicBoolean(false)

    /** d5 逐帧底图按引擎存：与光栅同理，异图引擎不共享。 */
    private val flashBases = java.util.WeakHashMap<Any, BaseEntry>()

    @Volatile private var flashSensorX = 0f

    @Volatile private var flashSensorY = 0f

    @Volatile private var flashFrameAt = 0L

    @Volatile private var flashRenderedX = 0f

    @Volatile private var flashRenderedY = 0f

    private val flashMotion = FlashCardSensorMotion()

    private val flashSettle = Runnable { requestFlashFrame() }

    @Volatile private var liquidSpeedCache = 1f

    @Volatile private var liquidSpeedReadAt = 0L

    private var liquidLastX = 0f

    private var liquidLastY = 0f

    private var liquidPinchSpan = 0f

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val rasterSettle = Runnable {
        rasterLowQuality = false
        requestRasterFrame()
    }

    private val liquidLoading = AtomicBoolean(false)

    /** 液态底图条目：位图、槽位身份、壁纸代与所属引擎同代，派生帧只回写这一代。 */
    private class LiquidEntry(
        val bitmap: Bitmap,
        val identity: String,
        val wallpaperId: Int,
        val owner: Any?,
    )

    @Volatile private var liquidEntry: LiquidEntry? = null

    private var rasterMediaVersion = -1

    @Volatile private var liquidWarpBase: Bitmap? = null

    @Volatile private var liquidWarpSource: Bitmap? = null

    @Volatile private var liquidWarpPixels: IntArray? = null

    /** 逐帧 tap 位移用的焦散法线场（与 [liquidWarpBase] 同尺寸），底图换代时重算。 */
    @Volatile private var liquidNormalField: FloatArray? = null

    /** 静态液态底图渲染时用的强度与时标，法线场按同一口径计算。 */
    @Volatile private var liquidWarpStrength = 0f

    @Volatile private var liquidWarpTime = 0f

    @Volatile private var liquidLattice: SpringLattice? = null

    @Volatile private var liquidTapRipple: TapRipple? = null

    @Volatile private var liquidLatticeW = 0

    @Volatile private var liquidLatticeH = 0

    @Volatile private var liquidPumping = false

    @Volatile private var liquidLastStepAt = 0L

    @Volatile private var liquidRenderAt = 0L

    private val gyroLock = Any()

    private val gyroIntegrator = RasterRotationMotion.Integrator()

    private val gyroMapper = RasterRotationMotion.AngleMapper()

    /** 面判定方法：`CanvasEngine.getSourceFlag()`；解析失败时退化为旧行为（按锁屏处理）。 */
    @Volatile private var sourceFlagMethod: java.lang.reflect.Method? = null

    /** 引擎绑定 flag 的读取方法（诊断用）。 */
    @Volatile private var flagsMethod: java.lang.reflect.Method? = null

    /** 每个引擎最近一次判面结果：两面交替绘制时不重复刷日志。 */
    private val engineSources = java.util.WeakHashMap<Any, Int>()
    private val imageEngines = java.util.WeakHashMap<Any, Boolean>()
    private class Crop(val source: Bitmap, val width: Int, val height: Int, val result: Bitmap)
    private val crops = java.util.WeakHashMap<Any, Crop>()

    @Volatile private var lockIndependentCache = false

    @Volatile private var lockIndependentReadAt = 0L

    private var gyroListener: SensorEventListener? = null

    private var screenReceiver: BroadcastReceiver? = null

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 32) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    fun install(api: XposedInterface, classLoader: ClassLoader) {
        if (installed) return
        installed = true
        this.api = api
        try {
            val engineClass = Class.forName(
                "com.android.systemui.wallpapers.ImageWallpaper\$CanvasEngine",
                false,
                classLoader,
            )
            val draw = engineClass.getDeclaredMethod("drawFrameOnCanvas", Bitmap::class.java)
                .apply { isAccessible = true }
            sourceFlagMethod = try {
                engineClass.getDeclaredMethod("getSourceFlag").apply { isAccessible = true }
            } catch (t: Throwable) {
                // 旧代没有面标识方法时保持旧行为，日志留证便于按机型判档。
                Lg.w(TAG, "getSourceFlag 解析失败，面判定退化为锁屏: ${t.javaClass.simpleName}")
                null
            }
            flagsMethod = try {
                engineClass.getMethod("getWallpaperFlags")
            } catch (t: Throwable) {
                null
            }
            api.hook(draw)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (!installed) return@intercept chain.proceed()
                    val engine = chain.getThisObject() ?: return@intercept chain.proceed()
                    val args = chain.getArgs()
                    val system = args.getOrNull(0) as? Bitmap ?: return@intercept chain.proceed()
                    synchronized(imageEngines) { imageEngines[engine] = true }
                    if (!Prefs.masterEnabled(api)) return@intercept chain.proceed()
                    AodImageCache.ensure(api, engine = true, ready = ::redrawImages)
                    val selected = AodImageCache.images
                    if (!AodWallpaperImages.custom(selected.home) && sourceFlagOf(engine) != SOURCE_FLAG_LOCK) {
                        return@intercept chain.proceed()
                    }
                    val lockEngine = sourceFlagOf(engine) == SOURCE_FLAG_LOCK
                    val home = !lockEngine || sharesWithHome()
                    val face = if (home) selected.home else selected.lock
                    val replacement = if (AodWallpaperImages.custom(face)) {
                        AodImageCache.bitmap(home)?.let { cropFor(engine, it, system) }
                    } else null
                    if (!lockEngine) {
                        if (replacement == null) return@intercept chain.proceed()
                        return@intercept chain.proceed(arrayOf<Any?>(replacement))
                    }
                    val original = if (AodWallpaperImages.custom(selected.lock)) {
                        if (home) AodImageCache.bitmap(false)?.let { cropFor(engine, it, system) } else replacement
                    } else system
                    val slot = currentSlot()
                    if (slot?.specialId == EffectCatalog.LOCK_SP_LENTICULAR) {
                        // 素材文本可能已更新：先刷新版次，否则缓存键不变、重建永不发生。
                        RasterMediaStore.read(api)
                    }
                    if (slot?.specialId != null) {
                        // 蒙版/图案文本同理：先刷新版次，缓存键才会随素材变化失效。
                        SpecialAssetStore.read(api)
                    }
                    if (original != null && slot != null &&
                        original.width > 0 && original.height > 0
                    ) {
                        engineRef = WeakReference(engine)
                        // 壁纸代在入口取一次快照：worker 在途换图时，这一轮必须仍按旧代记账。
                        val wallpaperId = wallpaperId()
                        val key = keyOf(slot, original.width, original.height, wallpaperId)
                        val frame = frameOf(engine)
                        val cached = frame.bitmap
                        if (cached != null && !cached.isRecycled &&
                            (frame.key == key || isRasterFrameCurrent(slot, frame.key, cached) ||
                                isLiquidFrameCurrent(slot, frame.key, cached) ||
                                isFlashFrameCurrent(slot, frame.key, cached))
                        ) {
                            // 命中也是这一帧正在画：派生帧必须回到当前引擎，不能留在上次构建的引擎。
                            if (slot.specialId != null) frameOwner = WeakReference(engine)
                            if (!sharesWithHome()) {
                                val replaced = args.toTypedArray()
                                replaced[0] = cached
                                logThrottled(
                                    "wallpaper-effect-hit",
                                    "replace engine=${System.identityHashCode(engine)} " +
                                        "src=${sourceFlagOf(engine)} ${cached.width}x${cached.height}",
                                )
                                return@intercept chain.proceed(replaced)
                            }
                            // 共享引擎只接收桌面底图，锁屏效果交给舞台。
                            logThrottled(
                                "wallpaper-effect-shared",
                                "跟随桌面：引擎保留原图，效果帧由舞台叠加 " +
                                    "${cached.width}x${cached.height}",
                            )
                            if (replacement == null) return@intercept chain.proceed()
                        } else {
                            requestBuild(slot, original, key, engine, wallpaperId)
                        }
                    }
                    if (replacement == null) chain.proceed() else chain.proceed(arrayOf<Any?>(replacement))
                }
            Lg.i(TAG, "mounted: ImageWallpaper\$CanvasEngine#drawFrameOnCanvas")
        } catch (t: Throwable) {
            Lg.w(TAG, "mount FAILED: ${t.javaClass.simpleName}: ${t.message}")
        }
        mountLiquidTouchSource(api, classLoader)
        registerScreenReceiver()
    }

    // 只在配置变更或图片解码完成时请求已有的静态引擎重绘。
    fun refreshImages() {
        if (!installed) return
        val before = AodImageCache.images
        AodImageCache.ensure(api, engine = true, force = true, ready = ::redrawImages)
        if (before != AodImageCache.images || synchronized(crops) { crops.isNotEmpty() }) {
            synchronized(crops) { crops.clear() }
            slotReadAt = 0L
            lockIndependentReadAt = 0L
            if (AodImageCache.images.empty || AodImageCache.bitmap(false) != null ||
                AodImageCache.bitmap(true) != null) redrawImages()
        }
    }

    private fun redrawImages() {
        if (!installed) return
        val targets = synchronized(imageEngines) { imageEngines.keys.toList() }
        targets.forEach { triggerRedraw(it) }
        frameListener?.invoke()
    }

    // 系统引擎会拉伸整张图片到画布，先居中裁到画布宽高比。
    private fun cropFor(engine: Any, image: Bitmap, original: Bitmap): Bitmap {
        val frame = (engine as? android.service.wallpaper.WallpaperService.Engine)?.surfaceHolder?.surfaceFrame
        val w = frame?.width()?.takeIf { it > 0 } ?: original.width
        val h = frame?.height()?.takeIf { it > 0 } ?: original.height
        val cached = synchronized(crops) { crops[engine] }
        if (cached != null && cached.source === image && cached.width == w && cached.height == h) return cached.result
        val width = minOf(image.width, (image.height.toLong() * w / h).toInt()).coerceAtLeast(1)
        val height = minOf(image.height, (image.width.toLong() * h / w).toInt()).coerceAtLeast(1)
        val result = Bitmap.createBitmap(image, (image.width - width) / 2, (image.height - height) / 2, width, height)
        synchronized(crops) { crops[engine] = Crop(image, w, h, result) }
        return result
    }

    /** 热重载停机点：清缓存与广播，避免逐代堆叠。 */
    fun shutdownForHotReload() {
        installed = false
        val restore = !AodImageCache.images.empty
        AodImageCache.clear()
        val targets = synchronized(imageEngines) { imageEngines.keys.toList().also { imageEngines.clear() } }
        if (restore) targets.forEach { triggerRedraw(it) }
        synchronized(crops) { crops.clear() }
        synchronized(engineFrames) { engineFrames.clear() }
        synchronized(engineSources) { engineSources.clear() }
        lockIndependentReadAt = 0L
        frameOwner = null
        frameListener = null
        engineRef = null
        slotCache = null
        slotReadAt = 0L
        unregisterGyro()
        synchronized(rasterBases) { rasterBases.clear() }
        clearFlashState()
        liquidPumping = false
        liquidEntry = null
        liquidWarpBase = null
        liquidWarpSource = null
        liquidWarpPixels = null
        liquidNormalField = null
        liquidLattice = null
        unregisterScreenReceiver()
    }

    /**
     * 当前引擎画的是哪一面：2=锁屏，1=桌面。
     *
     * 系统 `ImageWallpaper$CanvasEngine#getSourceFlag()` 按引擎绑定的壁纸 flag 返回。
     * 只有锁屏壁纸独立于桌面时系统才按 flag 分引擎；跟随桌面（同一张图）时锁屏 surface
     * 也绑在桌面 flag 上，此时按面放行会把锁屏效果一起丢掉，故维持旧行为。
     * 解析不到同样按锁屏处理。
     */
    private fun sourceFlagOf(engine: Any): Int {
        if (!lockWallpaperIndependent()) return SOURCE_FLAG_LOCK
        val m = sourceFlagMethod ?: return SOURCE_FLAG_LOCK
        return try {
            val flag = (m.invoke(engine) as? Int) ?: SOURCE_FLAG_LOCK
            synchronized(engineSources) {
                if (engineSources[engine] != flag) {
                    engineSources[engine] = flag
                    val flags = try {
                        flagsMethod?.invoke(engine) as? Int
                    } catch (t: Throwable) {
                        null
                    }
                    Lg.i(
                        TAG,
                        "engine source=${if (flag == SOURCE_FLAG_LOCK) "lock" else "home"} " +
                            "flag=$flag flags=$flags id=${System.identityHashCode(engine)}",
                    )
                }
            }
            flag
        } catch (t: Throwable) {
            SOURCE_FLAG_LOCK
        }
    }

    /** 锁屏跟随桌面：两面共用一份壁纸引擎，引擎不能换图，效果帧只能由锁屏舞台叠加层消费。 */
    fun sharesWithHome(): Boolean = !lockWallpaperIndependent()

    /** 舞台取最新效果帧：只读已发布位图（构建后不再回收），空表示尚未就绪。 */
    fun latestFrame(): Bitmap? = synchronized(engineFrames) {
        engineRef?.get()?.let { engineFrames[it]?.bitmap }
    }?.takeUnless { it.isRecycled }

    /** 新帧落定回调：舞台侧只做重绘，不参与帧生命周期。 */
    fun setFrameListener(listener: (() -> Unit)?) {
        frameListener = listener
    }

    /** 舞台需要一帧时让共享引擎按当前槽位重画一次（静态壁纸平时不出帧）。 */
    fun requestSharedFrame() {
        if (!sharesWithHome()) return
        engineRef?.get()?.let(::triggerRedraw)
    }

    /** 锁屏壁纸是否独立于桌面；跟随桌面时两面同一张图，按 flag 判面会误伤锁屏。 */
    private fun lockWallpaperIndependent(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lockIndependentReadAt < LOCK_INDEPENDENT_TTL_MS) return lockIndependentCache
        lockIndependentReadAt = now
        val independent = try {
            val ctx = Lg.processContext() ?: return lockIndependentCache
            WallpaperManager.getInstance(ctx).getWallpaperId(WallpaperManager.FLAG_LOCK) > 0
        } catch (t: Throwable) {
            false
        }
        if (independent != lockIndependentCache) {
            Lg.i(TAG, "lock-wallpaper independent=$independent")
        }
        lockIndependentCache = independent
        return independent
    }

    private fun currentSlot(): Slot? {
        val now = SystemClock.uptimeMillis()
        val cached = slotCache
        if (cached != null && now - slotReadAt < CONFIG_TTL_MS) return cached
        slotReadAt = now
        val a = api ?: return cached
        return try {
            val settings = EffectConfigStore.read(a)
            val resolved = EffectResolver.resolve(
                settings,
                EffectCapabilities(
                    hasGyro = gyroAvailable(),
                    // 锁屏壁纸链始终有底图，全景息屏门槛只约束息屏舞台
                    panoramaAodActive = true,
                    photoSceneAvailable = false,
                    scene3dActive = false,
                ),
            )
            val wp = resolved.lockWallpaper
            val sp = resolved.lockSpecial
            val wpOk = wp.applied && !wp.noop
            val spOk = sp.applied && !sp.noop
            val specialId = if (spOk) sp.effectiveId else null
            // 锁屏壁纸链只画锁屏面：液态效果按「锁屏液态效果减弱」开关打折。
            val spIntensity = com.coloros16.liquidglass.engine.effect.GlassWeakPolicy.intensity(
                com.coloros16.liquidglass.engine.SceneState.LOCK,
                specialId,
                (settings.param(EffectParams.LOCK_SP_INTENSITY) / 100f).coerceIn(0f, 1f),
                settings.aodGlassWeak,
                settings.lockGlassWeak,
            )
            val next = if (wpOk || spOk) {
                Slot(
                    if (wpOk) wp.effectiveId else EffectCatalog.LOCK_WP_NONE,
                    specialId,
                    (settings.param(EffectParams.LOCK_WP_INTENSITY) / 100f).coerceIn(0f, 1f),
                    spIntensity,
                    (settings.param(EffectParams.LOCK_SP_GYRO_GAIN) / 100f).coerceIn(0f, 2f),
                    (settings.param(EffectParams.LOCK_WP_BLUR) / 100f).coerceIn(0f, 1f),
                    settings.specialArea,
                    settings.liquidRefraction,
                )
            } else {
                null
            }
            slotCache = next
            syncSpecialSensor(next)
            next
        } catch (t: Throwable) {
            logThrottled("wallpaper-effect-config", "效果配置读失败 ${t.javaClass.simpleName}")
            cached
        }
    }

    private fun keyOf(
        slot: Slot,
        width: Int,
        height: Int,
        wallpaperId: Int = wallpaperId(),
    ): String =
        "${slotIdentity(slot)}|mv${RasterMediaStore.version}|$wallpaperId|${width}x$height"

    /** 槽位身份：配置一变逐帧缓存必须失效，否则旧强度/旧底图的帧会被当成当前帧复用。 */
    private fun slotIdentity(slot: Slot): String =
        "${slot.id}|${slot.specialId}|${slot.intensity}|${slot.spIntensity}|${slot.wallBlur}" +
            "|${slot.specialArea}|rg${slot.refractionGear}|sa${SpecialAssetStore.version}"

    private fun rasterFrameKey(
        slot: Slot,
        width: Int,
        height: Int,
        wallpaperId: Int = wallpaperId(),
    ): String =
        "raster|${slotIdentity(slot)}|mv${RasterMediaStore.version}|${width}x$height|$wallpaperId"

    private fun frameOf(engine: Any): Frame = synchronized(engineFrames) {
        engineFrames.getOrPut(engine) { Frame() }
    }

    private fun publishFrame(engine: Any?, key: String, bitmap: Bitmap) {
        if (engine == null) return
        synchronized(engineFrames) {
            val frame = engineFrames.getOrPut(engine) { Frame() }
            frame.bitmap = bitmap
            frame.key = key
        }
        frameListener?.invoke()
    }

    /** 逐帧派生图（半分辨率）只回写触发它的引擎，避免拿锁屏帧顶替桌面帧。 */
    private fun publishOwnerFrame(owner: Any?, key: String, bitmap: Bitmap) {
        if (owner == null) return
        publishFrame(owner, key, bitmap)
        engineRef = WeakReference(owner)
    }

    /** 光栅逐帧位图与当前槽位/素材/壁纸/尺寸一致时直接复用，避免拦截路径反复触发全量重建。 */
    private fun isRasterFrameCurrent(slot: Slot, frameKey: String, cached: Bitmap): Boolean {
        if (slot.specialId != EffectCatalog.LOCK_SP_LENTICULAR) return false
        if (cached.isRecycled) return false
        return frameKey == rasterFrameKey(slot, cached.width, cached.height)
    }

    private fun flashFrameKey(
        slot: Slot,
        width: Int,
        height: Int,
        wallpaperId: Int = wallpaperId(),
    ): String =
        "flash|${slotIdentity(slot)}|${width}x$height|$wallpaperId"

    /** 闪卡逐帧位图（d1 亮带 / d2 虹彩 / d3 光束 / d5 粒子）与当前槽位/壁纸一致时直接复用（内容随姿态变化，键不随姿态变）。 */
    private fun isFlashFrameCurrent(slot: Slot, frameKey: String, cached: Bitmap): Boolean {
        if (slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD &&
            slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD_D2 &&
            slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD_D3 &&
            slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD_D5
        ) {
            return false
        }
        if (cached.isRecycled) return false
        return frameKey == flashFrameKey(slot, cached.width, cached.height)
    }

    private fun wallpaperId(): Int {
        val selected = AodImageCache.images.lock
        if (AodWallpaperImages.custom(selected)) return selected.hashCode()
        val ctx = Lg.processContext() ?: return 0
        return runCatching {
            val wm = WallpaperManager.getInstance(ctx)
            wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) * 31 + wm.getWallpaperId(WallpaperManager.FLAG_LOCK)
        }.getOrDefault(0)
    }

    /**
     * 复制原图后异步构建效果层。
     *
     * 原图归壁纸引擎所有，绘制返回即回收，不能把引用带出本帧。
     */
    private fun requestBuild(slot: Slot, original: Bitmap, key: String, engine: Any, wallpaperId: Int) {
        if (!loading.compareAndSet(false, true)) return
        engineRef = WeakReference(engine)
        if (slot.specialId != null) frameOwner = WeakReference(engine)
        val source = try {
            original.copy(Bitmap.Config.ARGB_8888, false)
        } catch (t: Throwable) {
            loading.set(false)
            logThrottled("wallpaper-effect-copy", "壁纸复制失败 ${t.javaClass.simpleName}")
            return
        } ?: run {
            loading.set(false)
            return
        }
        val width = source.width
        val height = source.height
        if (slot.specialId != EffectCatalog.LOCK_SP_LIQUID) clearLiquidState()
        val media = if (slot.specialId == EffectCatalog.LOCK_SP_LENTICULAR) {
            RasterMediaStore.read(api)
        } else {
            RasterMediaSlots.Media()
        }
        val gallery = RasterGallery.images(media.cover, media.img1, media.img2)
        rasterGallerySize = gallery.size.coerceAtLeast(2)
        val mediaA = RasterMediaStore.bitmap(gallery.getOrNull(0), width, height)
        val mediaB = RasterMediaStore.bitmap(gallery.getOrNull(1), width, height)
        if (slot.specialId == EffectCatalog.LOCK_SP_LENTICULAR) {
            val baseWidth = (width / 2).coerceAtLeast(1)
            val baseHeight = (height / 2).coerceAtLeast(1)
            val version = RasterMediaStore.version
            val wanted = mediaA ?: source
            val frameKey = rasterFrameKey(slot, baseWidth, baseHeight, wallpaperId)
            synchronized(rasterBases) {
                val existing = rasterBases[engine]
                val bmp = existing?.bitmap
                if (bmp == null || bmp.isRecycled ||
                    bmp.width != baseWidth || bmp.height != baseHeight ||
                    rasterMediaVersion != version || existing.frameKey != frameKey
                ) {
                    rasterBases[engine] = BaseEntry(
                        Bitmap.createScaledBitmap(wanted, baseWidth, baseHeight, true),
                        frameKey,
                    )
                    rasterMediaVersion = version
                }
            }
        }
        if (slot.specialId == EffectCatalog.LOCK_SP_FLASH_CARD ||
            slot.specialId == EffectCatalog.LOCK_SP_FLASH_CARD_D2 ||
            slot.specialId == EffectCatalog.LOCK_SP_FLASH_CARD_D3 ||
            slot.specialId == EffectCatalog.LOCK_SP_FLASH_CARD_D5
        ) {
            val baseWidth = (width / 2).coerceAtLeast(1)
            val baseHeight = (height / 2).coerceAtLeast(1)
            val frameKey = flashFrameKey(slot, baseWidth, baseHeight, wallpaperId)
            synchronized(flashBases) {
                val existing = flashBases[engine]
                val bmp = existing?.bitmap
                if (bmp == null || bmp.isRecycled ||
                    bmp.width != baseWidth || bmp.height != baseHeight ||
                    existing.frameKey != frameKey
                ) {
                    val scaled = try {
                        Bitmap.createScaledBitmap(source, baseWidth, baseHeight, true)
                    } catch (t: Throwable) {
                        logThrottled("wallpaper-effect-flash-base", "闪卡帧基底创建失败 ${t.javaClass.simpleName}")
                        null
                    }
                    if (scaled != null) flashBases[engine] = BaseEntry(scaled, frameKey)
                }
            }
            synchronized(gyroLock) { flashMotion.reset() }
            flashSensorX = 0f
            flashSensorY = 0f
        } else if (flashBases.isNotEmpty()) {
            clearFlashState()
        }
        val accepted = RuntimeWorkPolicy.guarded({ error ->
            loading.set(false)
            Lg.w(TAG, "submit failed ${error.javaClass.simpleName}: ${error.message}")
        }) {
            worker.execute {
                val built = try {
                    val base = if (slot.id == EffectCatalog.LOCK_WP_NONE) {
                        null
                    } else {
                        AodEffectOverlay.renderForSurface(
                            slot.id, null, slot.intensity, source, width, height,
                            wallBlur = slot.wallBlur, specialArea = slot.specialArea,
                            refractionGear = slot.refractionGear,
                        )
                    }
                    val special = slot.specialId
                    if (special != null) {
                        val specialBase = mediaA ?: base ?: source
                        val out = AodEffectOverlay.renderForSurface(
                            null, special, slot.spIntensity, specialBase, width, height,
                            rasterSourceB = mediaB, wallBlur = slot.wallBlur,
                            specialArea = slot.specialArea,
                        )
                        if (base != null && base !== source) base.recycle()
                        out
                    } else {
                        base
                    }
                } catch (t: Throwable) {
                    Lg.w(TAG, "render failed ${t.javaClass.simpleName}: ${t.message}", t)
                    null
                } finally {
                    source.recycle()
                    loading.set(false)
                }
                if (built != null) {
                    publishFrame(engine, key, built)
                    if (slot.specialId == EffectCatalog.LOCK_SP_LIQUID) {
                        liquidEntry = LiquidEntry(built, slotIdentity(slot), wallpaperId, engine)
                        liquidWarpBase = null
                        liquidWarpSource = null
                        liquidWarpPixels = null
                        liquidNormalField = null
                        liquidWarpStrength = slot.spIntensity
                        liquidWarpTime = 0f
                        liquidLattice = null
                        liquidTapRipple?.reset()
                        ensureLiquidWarpBase(built)
                    }
                    Lg.i(
                        TAG,
                        "wallpaper-effect-ready id=${slot.id} sp=${slot.specialId} " +
                            "wpI=${slot.intensity} spI=${slot.spIntensity} wpB=${slot.wallBlur} " +
                            "out=${built.width}x${built.height}",
                    )
                    // 静态壁纸平时不重绘，构建完必须回到发起请求的引擎上重画一次。
                    triggerRedraw(engine)
                } else {
                    logThrottled("wallpaper-effect-fail", "效果层构建失败 id=${slot.id} sp=${slot.specialId}")
                }
            }
        }
        if (!accepted) {
            source.recycle()
            loading.set(false)
        }
    }

    /** 在壁纸引擎自己的线程上重画一帧：引擎线程由 ImageWallpaper 持有，跨线程直接锁画布不安全。 */
    private fun triggerRedraw(engine: Any) {
        try {
            val draw = engine.javaClass.getDeclaredMethod("drawFrameInternal").apply { isAccessible = true }
            val ownerField = engine.javaClass.getDeclaredField("this\$0").apply { isAccessible = true }
            val owner = ownerField.get(engine)
            val workerField = owner?.javaClass?.getDeclaredField("mWorker")?.apply { isAccessible = true }
            val handlerThread = workerField?.get(owner) as? android.os.HandlerThread
            val posted = handlerThread?.let { thread ->
                android.os.Handler(thread.looper).post {
                    runCatching { draw.invoke(engine) }.onFailure {
                        logThrottled("wallpaper-effect-redraw-call", "重画调用失败 ${it.javaClass.simpleName}: ${it.message}")
                    }
                }
            }
            if (posted != true) {
                logThrottled("wallpaper-effect-redraw", "引擎线程不可用，跳过重画")
            } else {
                logThrottled("wallpaper-effect-redraw", "posted engine=${System.identityHashCode(engine)}")
            }
        } catch (t: Throwable) {
            logThrottled("wallpaper-effect-redraw", "重画失败 ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * 液态 Q弹触摸源：锁屏根视图只观察不消费，按下处给弹簧格子一个冲量。
     *
     * 根视图的 dispatchTouchEvent 是 final 覆写，挂在 View 基类上收不到，必须挂具体类。
     */
    private fun mountLiquidTouchSource(api: XposedInterface, classLoader: ClassLoader) {
        val names = arrayOf(
            "com.android.systemui.shade.NotificationShadeWindowView",
            "com.android.systemui.statusbar.phone.NotificationShadeWindowView",
        )
        for (name in names) {
            try {
                val cls = Class.forName(name, false, classLoader)
                val method = cls.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
                api.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        try {
                            val ev = chain.getArg(0) as? MotionEvent
                            if (ev != null) noteLiquidTouch(ev)
                        } catch (t: Throwable) {
                            logThrottled("wallpaper-liquid-touch", "液态触摸失败 ${t.javaClass.simpleName}")
                        }
                        chain.proceed()
                    }
                Lg.i(TAG, "mounted: $name#dispatchTouchEvent (liquid touch)")
                return
            } catch (t: Throwable) {
                logThrottled("wallpaper-liquid-mount-$name", "未命中 $name: ${t.javaClass.simpleName}")
            }
        }
        Lg.w(TAG, "liquid touch source not found")
    }

    /** 液态手势：按下打冲量、单指拖动跟手、双指开合推拉，速度滑杆统一放大。 */
    private fun noteLiquidTouch(ev: MotionEvent) {
        val slot = currentSlot() ?: return
        if (slot.specialId != EffectCatalog.LOCK_SP_LIQUID) return
        val base = liquidEntry?.bitmap ?: return
        if (base.isRecycled) return
        val ctx = Lg.processContext() ?: return
        val dm = ctx.resources.displayMetrics
        if (dm.widthPixels <= 0 || dm.heightPixels <= 0) return
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val u = (ev.x / w).coerceIn(0f, 1f)
        val v = (ev.y / h).coerceIn(0f, 1f)
        val warp = ensureLiquidWarpBase(base) ?: return
        val lattice = ensureLiquidLattice(warp.first.width, warp.first.height)
        val speed = liquidSpeed()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                liquidLastX = ev.x
                liquidLastY = ev.y
                liquidPinchSpan = 0f
                lattice.touch(
                    u * 2f - 1f,
                    1f - v * 2f,
                    SpringLattice.TOUCH_IMPULSE_X * speed,
                    SpringLattice.TOUCH_IMPULSE_Y * speed,
                )
                val ripple = ensureLiquidTapRipple()
                ripple.tap(u, v)
                logThrottled(
                    "wallpaper-liquid-touch",
                    "液态按下 u=" + "%.3f".format(u) + " v=" + "%.3f".format(v) +
                        " speed=$speed tap=${ripple.activeCount()}",
                )
                startLiquidPump()
            }
            MotionEvent.ACTION_POINTER_DOWN -> liquidPinchSpan = touchSpan(ev)
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount >= 2) {
                    val span = touchSpan(ev)
                    if (liquidPinchSpan > 1f && span > 1f) {
                        val amount = ((span - liquidPinchSpan) / liquidPinchSpan).coerceIn(-0.2f, 0.2f)
                        if (abs(amount) > 0.002f) {
                            val cx = (ev.getX(0) + ev.getX(1)) * 0.5f
                            val cy = (ev.getY(0) + ev.getY(1)) * 0.5f
                            lattice.pinch(
                                (cx / w) * 2f - 1f,
                                1f - (cy / h) * 2f,
                                amount,
                                speed,
                            )
                        }
                    }
                    liquidPinchSpan = span
                } else {
                    val dx = (ev.x - liquidLastX) / w * 2f
                    val dy = -(ev.y - liquidLastY) / h * 2f
                    if (abs(dx) + abs(dy) > 1e-5f) {
                        lattice.drag(u * 2f - 1f, 1f - v * 2f, dx, dy, speed)
                    }
                    liquidLastX = ev.x
                    liquidLastY = ev.y
                }
                startLiquidPump()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // 抬起的手指可能是 0 号：拖动基准换到仍在屏上的手指，下一段 MOVE 不吃进累计位移。
                val keep = if (ev.actionIndex == 0) 1 else 0
                if (keep < ev.pointerCount) {
                    liquidLastX = ev.getX(keep)
                    liquidLastY = ev.getY(keep)
                }
                liquidPinchSpan = 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> liquidPinchSpan = 0f
        }
    }

    private fun touchSpan(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        val dx = ev.getX(0) - ev.getX(1)
        val dy = ev.getY(0) - ev.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** 液态速度滑杆：事件驱动按秒缓存，读失败保持上一档。 */
    private fun liquidSpeed(): Float {
        val now = SystemClock.uptimeMillis()
        if (now - liquidSpeedReadAt < 1000L) return liquidSpeedCache
        liquidSpeedReadAt = now
        val a = api ?: return liquidSpeedCache
        liquidSpeedCache = try {
            EffectConfigStore.read(a).param(EffectParams.LOCK_SP_SPEED).coerceIn(0.2f, 3f)
        } catch (t: Throwable) {
            liquidSpeedCache
        }
        return liquidSpeedCache
    }

    private fun ensureLiquidLattice(width: Int, height: Int): SpringLattice {
        val existing = liquidLattice
        if (existing != null && liquidLatticeW == width && liquidLatticeH == height) return existing
        val lattice = SpringLattice(width, height)
        liquidLattice = lattice
        liquidLatticeW = width
        liquidLatticeH = height
        return lattice
    }

    private fun ensureLiquidTapRipple(): TapRipple {
        val existing = liquidTapRipple
        if (existing != null) return existing
        val created = TapRipple()
        liquidTapRipple = created
        return created
    }

    /** 弹簧格子与触摸涟漪合成一个位移场：涟漪按原版焦散法线方向折射。 */
    private fun liquidField(
        lattice: SpringLattice,
        taps: List<LiquidEffectMath.Tap>,
        base: Bitmap,
    ): LiquidEffectMath.Field {
        val snapshot = lattice.snapshot()
        if (taps.isEmpty()) return snapshot
        val normals = liquidNormalField
        val warp = liquidWarpBase
        val ripple = if (normals != null && warp != null && !warp.isRecycled) {
            LiquidEffectMath.tapFieldWithNormals(
                normals, warp.width, warp.height, taps,
                warp.width.toFloat() / warp.height,
            )
        } else {
            LiquidEffectMath.tapField(taps, base.width.toFloat() / base.height.toFloat())
        }
        val tmp = FloatArray(2)
        return LiquidEffectMath.Field { u, v, out ->
            snapshot.displacementAt(u, v, out)
            ripple.displacementAt(u, v, tmp)
            out[0] += tmp[0]
            out[1] += tmp[1]
        }
    }

    /** 触摸逐帧只扭曲半分辨率底图：整幅焦散重算太贵，双线性取样足够跟手。 */
    private fun ensureLiquidWarpBase(base: Bitmap): Pair<Bitmap, IntArray>? {
        val cached = liquidWarpBase
        val pixels = liquidWarpPixels
        if (cached != null && !cached.isRecycled && pixels != null && liquidWarpSource === base) {
            return cached to pixels
        }
        val w = (base.width / LIQUID_WARP_DIVISOR).coerceAtLeast(1)
        val h = (base.height / LIQUID_WARP_DIVISOR).coerceAtLeast(1)
        val scaled = try {
            Bitmap.createScaledBitmap(base, w, h, true)
        } catch (t: Throwable) {
            logThrottled("wallpaper-liquid-scale", "缩放失败 ${t.javaClass.simpleName}")
            return null
        }
        val buffer = IntArray(w * h)
        scaled.getPixels(buffer, 0, w, 0, 0, w, h)
        liquidWarpBase = scaled
        liquidWarpSource = base
        liquidWarpPixels = buffer
        liquidLattice = null
        liquidTapRipple?.reset()
        liquidNormalField = try {
            LiquidEffectMath.normalField(w, h, w.toFloat() / h, liquidWarpTime, LiquidEffectMath.paramsFor(liquidWarpStrength))
        } catch (t: Throwable) {
            logThrottled("wallpaper-liquid-normal", "法线场计算失败 ${t.javaClass.simpleName}，退回径向")
            null
        }
        return scaled to buffer
    }

    private fun startLiquidPump() {
        if (liquidPumping) return
        liquidPumping = true
        liquidLastStepAt = 0L
        mainHandler.post { Choreographer.getInstance().postFrameCallback(liquidFrameCallback) }
    }

    /** 帧回调只在回弹期间存在；位移落零立即停，不留常驻帧循环。 */
    private val liquidFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!liquidPumping) return
            val lattice = liquidLattice
            val entry = liquidEntry
            val base = entry?.bitmap
            if (lattice == null || entry == null || base == null || base.isRecycled) {
                liquidPumping = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val dt = if (liquidLastStepAt == 0L) {
                1f / 60f
            } else {
                ((now - liquidLastStepAt) / 1000f).coerceIn(0.004f, 0.05f)
            }
            liquidLastStepAt = now
            lattice.step(dt)
            val ripple = liquidTapRipple
            ripple?.step(dt)
            val taps = ripple?.taps() ?: emptyList()
            val moving = lattice.maxAbsDisplacement() > LIQUID_STOP_DISPLACEMENT ||
                (ripple?.maxStrength() ?: 0f) > LIQUID_TAP_STOP_STRENGTH
            if (!moving) {
                liquidPumping = false
                liquidLastStepAt = 0L
                lattice.reset()
                ripple?.reset()
                logThrottled("wallpaper-liquid-stop", "液态回弹结束")
            }
            val due = now - liquidRenderAt >= LIQUID_FRAME_MIN_MS
            if (!moving || due) {
                liquidRenderAt = now
                requestLiquidFrame(entry, liquidField(lattice, taps, base), final = !moving)
            }
            if (moving) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun requestLiquidFrame(entry: LiquidEntry, field: LiquidEffectMath.Field, final: Boolean) {
        if (!liquidLoading.compareAndSet(false, true)) return
        // 条目已被新底取代就不再出帧，避免旧图继续排队。
        if (liquidEntry !== entry) {
            liquidLoading.set(false)
            return
        }
        val warp = ensureLiquidWarpBase(entry.bitmap)
        if (warp == null) {
            liquidLoading.set(false)
            return
        }
        val (warpBase, pixels) = warp
        val w = warpBase.width
        val h = warpBase.height
        val publishedKey = liquidFrameKey(entry.identity, w, h, entry.wallpaperId)
        worker.execute {
            val built = try {
                val out = LiquidEffectMath.warpPixels(pixels, w, h, field)
                Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
            } catch (t: Throwable) {
                Lg.w(TAG, "liquid warp failed ${t.javaClass.simpleName}: ${t.message}")
                null
            } finally {
                liquidLoading.set(false)
            }
            if (built != null && liquidEntry === entry) {
                publishOwnerFrame(entry.owner, publishedKey, built)
                if (final) logThrottled("wallpaper-liquid-frame", "液态回弹落定 ${w}x$h")
                engineRef?.get()?.let(::triggerRedraw)
            }
        }
    }

    private fun liquidFrameKey(identity: String, width: Int, height: Int, wallpaperId: Int): String =
        "liquid|$identity|${width}x$height|$wallpaperId"

    private fun isLiquidFrameCurrent(slot: Slot, frameKey: String, cached: Bitmap): Boolean {
        if (slot.specialId != EffectCatalog.LOCK_SP_LIQUID) return false
        if (cached.isRecycled) return false
        return frameKey == liquidFrameKey(slotIdentity(slot), cached.width, cached.height, wallpaperId())
    }

    private fun clearLiquidState() {
        liquidPumping = false
        liquidLastStepAt = 0L
        liquidRenderAt = 0L
        liquidEntry = null
        liquidWarpBase = null
        liquidWarpSource = null
        liquidWarpPixels = null
        liquidLattice = null
    }

    /** 陀螺仪是否可用：只在槽位缓存失效时读一次，getDefaultSensor 走服务端缓存。 */
    private fun gyroAvailable(): Boolean = try {
        Lg.processContext()?.getSystemService(SensorManager::class.java)
            ?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
    } catch (t: Throwable) {
        false
    }

    /**
     * 姿态驱动挂载：光栅与闪卡（d1/d2/d3/d5）都需要陀螺仪，仅传感器回调驱动，不轮询。
     *
     * 光栅用角度换 A/B 进度；d1 用姿态平移亮带相位；d2 换虹彩中心；d3 换光束中心；d5 换粒子闪烁相位。
     * 切走即注销并清帧基底。
     */
    private fun syncSpecialSensor(slot: Slot?) {
        when (slot?.specialId) {
            EffectCatalog.LOCK_SP_LENTICULAR -> {
                synchronized(gyroLock) { gyroMapper.gain = slot.gyroGain }
                registerGyro()
            }
            EffectCatalog.LOCK_SP_FLASH_CARD,
            EffectCatalog.LOCK_SP_FLASH_CARD_D2,
            EffectCatalog.LOCK_SP_FLASH_CARD_D3,
            EffectCatalog.LOCK_SP_FLASH_CARD_D5 -> registerGyro()
            else -> {
                unregisterGyro()
                synchronized(rasterBases) { rasterBases.clear() }
                clearFlashState()
            }
        }
    }

    private fun clearFlashState() {
        synchronized(flashBases) { flashBases.clear() }
        flashSensorX = 0f
        flashSensorY = 0f
        flashFrameAt = 0L
        flashRenderedX = 0f
        flashRenderedY = 0f
        mainHandler.removeCallbacks(flashSettle)
        synchronized(gyroLock) { flashMotion.reset() }
    }

    private fun registerGyro() {
        if (gyroListener != null) return
        val ctx = Lg.processContext() ?: run {
            logThrottled("wallpaper-effect-gyro", "进程 context 为空，光栅保持静止")
            return
        }
        val manager = ctx.getSystemService(SensorManager::class.java) ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: run {
            logThrottled("wallpaper-effect-gyro", "无陀螺仪，光栅保持静止")
            return
        }
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor?.type != Sensor.TYPE_GYROSCOPE) return
                when (slotCache?.specialId) {
                    EffectCatalog.LOCK_SP_LENTICULAR -> onRasterGyro(event)
                    EffectCatalog.LOCK_SP_FLASH_CARD,
                    EffectCatalog.LOCK_SP_FLASH_CARD_D2,
                    EffectCatalog.LOCK_SP_FLASH_CARD_D3,
                    EffectCatalog.LOCK_SP_FLASH_CARD_D5 -> onFlashGyro(event)
                }
            }
        }
        val ok = manager.registerListener(
            listener, sensor, SensorManager.SENSOR_DELAY_GAME, Handler(Looper.getMainLooper()),
        )
        if (!ok) {
            logThrottled("wallpaper-effect-gyro", "陀螺仪注册被拒")
            return
        }
        synchronized(gyroLock) {
            gyroIntegrator.reset()
            gyroMapper.reset()
            flashMotion.reset()
        }
        rasterIndex = 0f
        rasterSpring.reset(0f)
        mainHandler.removeCallbacks(rasterSpringTick)
        flashSensorX = 0f
        flashSensorY = 0f
        gyroListener = listener
        val gain = synchronized(gyroLock) { gyroMapper.gain }
        Lg.i(TAG, "gyro mounted: 光栅随俯仰角驱动 gain=$gain")
    }

    /**
     * 光栅：俯仰角换图集进度，先经原版角度弹簧再逐帧重画。
     *
     * 目标仍按整数度去死区截断，静止噪声不会触发重画；弹簧只补「停手后收尾」这一段。
     */
    private fun onRasterGyro(event: SensorEvent) {
        val fixed: Float
        synchronized(gyroLock) {
            if (!gyroIntegrator.onGyro(event.values, event.timestamp)) return
            fixed = gyroMapper.fixedAngle(gyroIntegrator.pitchDegrees(), rasterGallerySize)
        }
        rasterSpring.setRange(
            RasterRotationMotion.maxAngleFor(rasterGallerySize),
            RasterRotationMotion.maxAngleDurationFor(rasterGallerySize),
        )
        if (!rasterSpring.setTarget(fixed)) return
        logThrottled(
            "wallpaper-effect-raster-spring",
            "target=$fixed dur=${rasterSpring.durationFor(fixed - rasterSpring.current)}",
        )
        mainHandler.removeCallbacks(rasterSpringTick)
        mainHandler.post(rasterSpringTick)
    }

    /** 弹簧补帧：只在动画期自调度，收敛即停。 */
    private val rasterSpringTick: Runnable = Runnable {
        if (gyroListener == null || slotCache?.specialId != EffectCatalog.LOCK_SP_LENTICULAR) {
            rasterSpringAt = 0L
            return@Runnable
        }
        val now = SystemClock.uptimeMillis()
        val dt = if (rasterSpringAt == 0L) 1f / 60f else (now - rasterSpringAt) / 1000f
        rasterSpringAt = now
        val angle = rasterSpring.step(dt)
        val running = rasterSpring.isRunning
        if (running && now - rasterFrameAt < RASTER_FRAME_MIN_MS) {
            mainHandler.postDelayed(rasterSpringTick, RASTER_SPRING_FRAME_MS)
            return@Runnable
        }
        rasterFrameAt = now
        applyRasterIndex(gyroMapper.progressOfFixed(angle, rasterGallerySize), lowQuality = running)
        if (running) {
            mainHandler.postDelayed(rasterSpringTick, RASTER_SPRING_FRAME_MS)
        } else {
            rasterSpringAt = 0L
            rasterLowQuality = false
            mainHandler.removeCallbacks(rasterSettle)
            mainHandler.postDelayed(rasterSettle, 260L)
            logThrottled("wallpaper-effect-raster-spring-done", "done angle=$angle")
        }
    }

    /** 把角度换出的进度落到帧对与 shader 参数，并请求重画。 */
    private fun applyRasterIndex(index: Float, lowQuality: Boolean) {
        if (abs(index - rasterIndex) >= 0.0005f) {
            rasterIndex = index
            val frame = RasterGallery.frame(index, rasterGallerySize)
            rasterFrameA = frame.a
            rasterFrameB = frame.b
            rasterMix = frame.progressM
            rasterAlpha = frame.progressA
            rasterDirection = frame.direction
        }
        rasterLowQuality = lowQuality
        requestRasterFrame()
    }

    /** d5 粒子：姿态角换闪烁相位，节流窗口内的新姿态留给一次延迟补帧，保证弹簧落点被画到。 */
    private fun onFlashGyro(event: SensorEvent) {
        var sx = 0f
        var sy = 0f
        val changed = synchronized(gyroLock) {
            if (flashMotion.onGyro(event.values, event.timestamp)) {
                sx = flashMotion.sensorX
                sy = flashMotion.sensorY
                true
            } else {
                false
            }
        }
        if (!changed) return
        val now = SystemClock.uptimeMillis()
        if (abs(sx - flashSensorX) < 0.002f && abs(sy - flashSensorY) < 0.002f) return
        flashSensorX = sx
        flashSensorY = sy
        if (now - flashFrameAt < 40L) {
            mainHandler.removeCallbacks(flashSettle)
            mainHandler.postDelayed(flashSettle, 90L)
            return
        }
        flashFrameAt = now
        requestFlashFrame()
    }

    private fun unregisterGyro() {
        mainHandler.removeCallbacks(rasterSpringTick)
        rasterSpringAt = 0L
        val listener = gyroListener ?: return
        gyroListener = null
        val manager = Lg.processContext()?.getSystemService(SensorManager::class.java)
        runCatching { manager?.unregisterListener(listener) }
    }

    /** 光栅逐帧重画：半分辨率、单飞，渲染期间的新角度直接丢弃。 */
    private fun requestRasterFrame() {
        val slot = slotCache ?: return
        if (slot.specialId != EffectCatalog.LOCK_SP_LENTICULAR) return
        if (!rasterLoading.compareAndSet(false, true)) return
        val owner = frameOwner?.get()
        val entry = owner?.let { synchronized(rasterBases) { rasterBases[it] } }
        val base = entry?.bitmap
        if (owner == null || entry == null || base == null || base.isRecycled) {
            rasterLoading.set(false)
            return
        }
        // 底图代必须仍是当前槽位/壁纸的代；换图后新底还没建出来时，旧底不许冒充新代。
        if (entry.frameKey != rasterFrameKey(slot, base.width, base.height)) {
            rasterLoading.set(false)
            return
        }
        val media = RasterMediaStore.read(api)
        val gallery = RasterGallery.images(media.cover, media.img1, media.img2)
        rasterGallerySize = gallery.size.coerceAtLeast(2)
        val aIndex = rasterFrameA
        val bIndex = rasterFrameB
        val frameA = RasterMediaStore.bitmap(gallery.getOrNull(aIndex), base.width, base.height) ?: base
        val frameB = RasterMediaStore.bitmap(gallery.getOrNull(bIndex), base.width, base.height)
        val mix = rasterMix
        val alpha = rasterAlpha
        val direction = rasterDirection
        logThrottled(
            "wallpaper-effect-raster-frame",
            "raster index=$rasterIndex mix=$mix alpha=$alpha dir=$direction " +
                "gal=${gallery.size} a=$aIndex b=$bIndex",
        )
        val accepted = RuntimeWorkPolicy.guarded({ error ->
            rasterLoading.set(false)
            logThrottled(
                "wallpaper-effect-raster",
                "submit failed ${error.javaClass.simpleName}: ${error.message}",
            )
        }) {
            worker.execute {
                val started = SystemClock.uptimeMillis()
                val built = try {
                    AodEffectOverlay.renderForSurface(
                        null, slot.specialId, slot.spIntensity, frameA, base.width, base.height,
                        mix, alpha, direction, rasterLowQuality, frameB, wallBlur = slot.wallBlur,
                    )
                } catch (t: Throwable) {
                    Lg.w(TAG, "raster render failed ${t.javaClass.simpleName}: ${t.message}")
                    null
                } finally {
                    rasterLoading.set(false)
                }
                logThrottled(
                    "wallpaper-effect-raster-cost",
                    "raster ${base.width}x${base.height} lowQ=$rasterLowQuality " +
                        "cost=${SystemClock.uptimeMillis() - started}ms",
                )
                if (built != null && synchronized(rasterBases) { rasterBases[owner] } === entry) {
                    publishOwnerFrame(owner, entry.frameKey, built)
                    engineRef?.get()?.let(::triggerRedraw)
                }
                if (rasterMix != mix || rasterAlpha != alpha) {
                    requestRasterFrame()
                }
            }
        }
        if (!accepted) rasterLoading.set(false)
    }

    /** 闪卡逐帧重画（d1 亮带随姿态平移 / d2 虹彩中心 / d3 光束中心 / d5 粒子闪烁）：半分辨率、单飞，渲染期间的新姿态丢弃，落点由延迟补帧兜住。 */
    private fun requestFlashFrame() {
        val slot = slotCache ?: return
        if (slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD &&
            slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD_D2 &&
            slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD_D3 &&
            slot.specialId != EffectCatalog.LOCK_SP_FLASH_CARD_D5
        ) {
            return
        }
        val owner = frameOwner?.get()
        val entry = owner?.let { synchronized(flashBases) { flashBases[it] } }
        val base = entry?.bitmap
        if (owner == null || entry == null || base == null || base.isRecycled) return
        // 与光栅同理：底图代不匹配当前槽位/壁纸时不出派生帧。
        if (entry.frameKey != flashFrameKey(slot, base.width, base.height)) return
        val sx = flashSensorX
        val sy = flashSensorY
        val slotKey = entry.frameKey
        val ownerKey = frameOf(owner).key
        if (ownerKey == slotKey &&
            abs(sx - flashRenderedX) < 0.001f && abs(sy - flashRenderedY) < 0.001f
        ) {
            return
        }
        if (!flashLoading.compareAndSet(false, true)) {
            mainHandler.removeCallbacks(flashSettle)
            mainHandler.postDelayed(flashSettle, 90L)
            return
        }
        val accepted = RuntimeWorkPolicy.guarded({ error ->
            flashLoading.set(false)
            logThrottled(
                "wallpaper-effect-flash",
                "submit failed ${error.javaClass.simpleName}: ${error.message}",
            )
        }) {
            worker.execute {
                val started = SystemClock.uptimeMillis()
                val built = try {
                    AodEffectOverlay.renderForSurface(
                        null, slot.specialId, slot.spIntensity, base, base.width, base.height,
                        flashSensorX = sx, flashSensorY = sy, wallBlur = slot.wallBlur,
                    )
                } catch (t: Throwable) {
                    Lg.w(TAG, "flash render failed ${t.javaClass.simpleName}: ${t.message}")
                    null
                } finally {
                    flashLoading.set(false)
                }
                logThrottled(
                    "wallpaper-effect-flash-cost",
                    "flash ${base.width}x${base.height} sensor=$sx,$sy " +
                        "cost=${SystemClock.uptimeMillis() - started}ms",
                )
                if (built != null && synchronized(flashBases) { flashBases[owner] } === entry) {
                    publishOwnerFrame(owner, slotKey, built)
                    flashRenderedX = sx
                    flashRenderedY = sy
                    engineRef?.get()?.let(::triggerRedraw)
                }
            }
        }
        if (!accepted) flashLoading.set(false)
    }

    /** 亮屏与换壁纸事件驱动重画：效果配置可能刚改过，壁纸帧本身不会自行刷新。 */
    private fun registerScreenReceiver() {
        val ctx = Lg.processContext()?.applicationContext
        if (ctx == null) {
            logThrottled("wallpaper-effect-screen", "进程 context 为空，亮屏重画未挂")
            return
        }
        unregisterScreenReceiver()
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (screenReceiver !== this) {
                        runCatching { ctx.unregisterReceiver(this) }
                        return
                    }
                    if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                        unregisterGyro()
                    } else {
                        if (intent?.action == Intent.ACTION_WALLPAPER_CHANGED) {
                            // 换壁纸可能改变锁屏是否独立：面判定缓存立刻作废。
                            lockIndependentReadAt = 0L
                            synchronized(engineSources) { engineSources.clear() }
                        }
                        syncSpecialSensor(currentSlot())
                    }
                    engineRef?.get()?.let(::triggerRedraw)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                ctx.registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        } catch (t: Throwable) {
            logThrottled("wallpaper-effect-screen", "广播注册失败 ${t.javaClass.simpleName}")
        }
    }

    private fun unregisterScreenReceiver() {
        val old = screenReceiver ?: return
        screenReceiver = null
        val ctx = Lg.processContext()?.applicationContext ?: return
        runCatching { ctx.unregisterReceiver(old) }
    }
}
