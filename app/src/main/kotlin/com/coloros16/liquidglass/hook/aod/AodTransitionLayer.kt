package com.coloros16.liquidglass.hook.aod

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import com.coloros16.liquidglass.engine.edit.ClockLayout
import com.coloros16.liquidglass.engine.edit.ClockText
import com.coloros16.liquidglass.config.ElementOffsetStore
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.AodDrift
import com.coloros16.liquidglass.engine.AodInfoRow
import com.coloros16.liquidglass.engine.AodContentPolicy
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.ui.aod.ClockGlass
import com.coloros16.liquidglass.ui.aod.ClockGlassShader
import com.coloros16.liquidglass.ui.aod.ClockGlyphPainter
import com.coloros16.liquidglass.ui.aod.DepthParallaxRenderer
import com.coloros16.liquidglass.ui.aod.EditChromePainter
import com.coloros16.liquidglass.engine.BackdropFit
import com.coloros16.liquidglass.engine.EffectOverlayPolicy
import com.coloros16.liquidglass.engine.effect.DepthParallaxMotion
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.ExitFadeState
import com.coloros16.liquidglass.engine.FeatherPainter
import com.coloros16.liquidglass.engine.ClockLayoutBridge
import com.coloros16.liquidglass.engine.ClockAnchor
import com.coloros16.liquidglass.engine.ClockNotificationBounds
import com.coloros16.liquidglass.engine.LockHeaderLayout
import com.coloros16.liquidglass.hook.KeyguardClockLayoutHook
import com.coloros16.liquidglass.engine.ClockPerspective
import com.coloros16.liquidglass.engine.MaskGeometry
import com.coloros16.liquidglass.engine.MaskShape
import com.coloros16.liquidglass.engine.PortraitSource
import com.coloros16.liquidglass.engine.RevealDimPolicy
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SkyBranchPolicy
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.DirectUnlockPolicy
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.TransitionParams
import com.coloros16.liquidglass.engine.WorldDrawPolicy
import com.coloros16.liquidglass.engine.WorldMaskPolicy
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.hook.WallpaperEffectHook
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.AodSceneSpec
import io.github.libxposed.api.XposedInterface

/**
 * 三态转场自绘层：只读引擎输出画遮罩与明暗，不重绘系统内容。
 *
 * 挂在 AOD 根布局内，不可点击、不拦触摸；无转场时整层透明。
 */
class AodTransitionLayer(context: Context) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val maskPath = Path()
    private val rect = RectF()

    /** 退出淡出状态按层各持一份：舞台层与覆盖窗口层同进程并存，不能共用。 */
    private val exitFade = ExitFadeState()

    private var params: TransitionParams? = null
    private var dim = 0f
    private var active = false
    val transitionPlaying: Boolean get() = active
    private var effectId: String? = null
    private var effectSpecialId: String? = null
    private var effectSpecialArea: String = com.coloros16.liquidglass.engine.effect.EffectSettings.AREA_AUTO

    /** 液态折射档：进效果层键，换档才重建。 */
    private var effectRefraction: Int =
        com.coloros16.liquidglass.engine.effect.LiquidEffectMath.DEFAULT_REFRACTION_GEAR
    private var effectIntensity = 1f
    private var effectWallIntensity = 1f
    private var effectWallBlur = 0f
    private var effectWall: android.graphics.Bitmap? = null
    private var effectRasterB: android.graphics.Bitmap? = null
    private var effectZoom = 1f
    private var effectAlpha = 0f
    /** 全景息屏：效果按息屏档渲染（玻璃线宽/偏移取 AOD 真值）。 */
    private var effectAod = false
    /**
     * 本层上次精确命中时画出去的效果层、身份键与纹理密度。
     *
     * 全局槽位被别的面按另一档缩放重建时，本层仍按自己这档兜住；
     * 只有密度相同才复用，避免把错档纹理长期钉在屏上。
     */
    private var effectLastDrawn: android.graphics.Bitmap? = null
    private var effectLastDrawnTag = ""
    private var effectLastDrawnPz = 0
    private val effectPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** 锁屏跟随桌面：引擎保留原图，锁屏面由本层叠加引擎已构建的效果帧。 */
    private var sharedWallpaper = false
    private var sharedFrameLoggedAt = 0L
    private var frameRevealLoggedAt = 0L
    private var worldMaskLoggedAt = 0L
    private var effectFitLoggedAt = 0L
    private var effectSkipLoggedAt = 0L
    private var effectSkipReason = ""
    private var subjectSkipLoggedAt = 0L
    private var subjectSkipReason = ""
    private var subjectDrawLoggedAt = 0L

    /** 3D 景深视差：姿态弹簧 + 陀螺仪回调，只在效果在场且锁屏面时注册。 */
    private val depthParallax = DepthParallaxMotion()
    private var depthSensor: SensorEventListener? = null
    private var depthSensorManager: SensorManager? = null
    private var depthInvalidateAt = 0L
    private var depthLogAt = 0L
    private var depthStateLogAt = 0L
    private var maskVeilLoggedAt = 0L
    private var maskVeilKey = ""
    private var maskSplitLoggedAt = 0L
    private var maskSplitKey = ""

    /** 静止态手绘重放续帧请求：挂载方注入，播完由静止帧回调自行撤。 */
    var stillReplayWake: ((AodTransitionLayer) -> Unit)? = null

    private var worldSpec: AodSceneSpec? = null
    private var worldState = SceneState.AOD
    private var worldEdge: TransitionEdge? = null
    private var worldT = 0f
    private var worldAodAlpha = 0f
    private var worldSpinDeg = 0f
    private var worldAllowDynamic = false
    private var worldColorMix = 0f
    private var worldDrawn = false
    private var effectDrawnInWorld = false
    private var worldTiltDeg = 0f
    private var worldWallpaperScale = 1f
    private var worldAccent = 0
    private var worldApi: XposedInterface? = null
    private val moonTrack = com.coloros16.liquidglass.engine.MoonSceneHandoff.Track()

    fun takeMoonFrame(source: AodTransitionLayer, spec: AodSceneSpec?): Boolean =
        spec?.moon == true && source.worldSpec?.contract?.id == spec.contract.id && moonTrack.takeFrom(source.moonTrack)

    private var worldMoonLockIndex = 0
    private var worldMoonHomeIndex = 0
    private var worldUseSystemWallpaper = true
    /** 全景息屏：无场景契约时仍画「锁屏壁纸 × 压暗」底图。 */
    private var worldFullWallpaper = false
    private var worldFramePair = false
    private var worldCropX = 0.5f
    private var worldCropY = 0.5f
    private var worldCropSize = 1f
    private var worldCropAngle = 0f
    private val skyCounts = AodSkyRenderer.Counts()
    private var skyLoggedAt = 0L

    private var contentAlpha = 1f

    /** 解锁界面（密码盘）在场：只铺压暗，自绘钟与效果让位。 */
    private var bouncerVeil = false
    private var veilLoggedAt = 0L

    private var selfClock: SelfDrawnClock? = null
    private var selfClockMinute = Long.MIN_VALUE
    private var selfClockTime = ""
    private var selfClockDate = ""
    private var selfClockLoggedAt = 0L
    /** 个性文字款的息屏问候语：预览与真机同一句，只在息屏面出。 */
    private var greeting = false
    private var greetingLoggedAt = 0L
    private var greetingOffsetCache: Triple<String, Long, com.coloros16.liquidglass.engine.edit.ElementOffset>? = null
    private var greetingOffsetAt = 0L
    private val greetingPainter = com.coloros16.liquidglass.ui.aod.AodGreetingPainter()
    private val greetingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var infoBattery = true
    private var infoNotificationIcon = true
    private var infoScene = false
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clockSubPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clockBounds = RectF()

    /** 测量专用画笔：measureTime 会改写 typeface/textSize/字距，不能与绘制画笔共用。 */
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var tickReceiver: BroadcastReceiver? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    /**
     * 世界层内容不透明度：只压效果贴图与压暗，自绘时钟不受影响。
     *
     * 覆盖舞台尾段淡出用它，钟才能飞到落点再交接，而不是半路跟着窗一起淡没。
     */
    /** 月球交接落地点：壁纸服务发布，挂载方在边起播时读取；用于蒙层与壁纸同帧。 */
    fun bindMoonLanding(lockIndex: Int, homeIndex: Int) {
        if (worldMoonLockIndex == lockIndex && worldMoonHomeIndex == homeIndex) return
        worldMoonLockIndex = lockIndex
        worldMoonHomeIndex = homeIndex
        invalidate()
    }

    fun bindContentAlpha(a: Float) {
        val next = a.coerceIn(0f, 1f)
        if (contentAlpha == next) return
        contentAlpha = next
        invalidate()
    }

    /**
     * 解锁界面压暗开关：密码盘在层之上，本层只铺一层半透明黑把背景压暗。
     *
     * 自绘钟与效果贴图同时让位，避免透过透明键盘区与「输入密码」文案抢可读性。
     */
    fun bindBouncerVeil(on: Boolean) {
        if (bouncerVeil == on) return
        bouncerVeil = on
        if (on) veilLoggedAt = 0L
        invalidate()
    }

    /** 由挂载方逐帧写入；数值全部来自引擎，本层不自算。 */
    /** 本层挂在哪一面（息屏根=AOD，窗口根=LOCK）；静止期是否画世界层由它决定。 */
    var surface: SceneState = SceneState.AOD
        set(value) {
            if (field == SceneState.LOCK && value != field) releaseLockLayout()
            if (field == SceneState.AOD && value != field) releaseAodLayout()
            field = value
        }

    /**
     * 覆盖窗承载息屏→桌面：本层自铺黑底并随整层淡出。
     *
     * 桌面在息屏窗撤掉那刻就亮起来，不自铺黑底会先露桌面、再被整屏压暗盖一遍，
     * 实测成一记压暗脉动。
     */
    var veilOverHome = false

    /**
     * 换宿主期间的绘制面：息屏根被系统摘掉、层改挂到锁屏根后，
     * 新边还没起播，这段时间仍要按息屏面出像素，否则屏幕会空一段。
     */
    var heldSurface: SceneState? = null

    /** 持握面服务的那条边：边起播/换边/走完都要按它判定何时交回宿主面。 */
    var heldEdge: TransitionEdge? = null

    fun bind(source: TransitionParams?, sceneLayers: SystemSceneMotion.Layers?, playing: Boolean) {
        if (source == null && sceneLayers == null) {
            // 无参无层 = 本帧不画任何东西，压暗/效果/世界层必须一起撤
            release()
            return
        }
        val nextDim = if (sceneLayers != null) sceneLayers.dim else dim
        // 同参重推不续帧：静止期宿主每次绘制都会重推一遍，照旧 invalidate 会自己把自己续成无限重绘
        val changed = playing || active || params !== source || dim != nextDim
        params = source
        dim = nextDim
        active = playing
        if (changed) invalidate()
    }

    /** 壁纸效果叠加：id 与不透明度由挂载方按当前态与转场进度写入，zoom 与壁纸底同框。 */
    fun bindEffect(
        id: String?,
        alpha: Float,
        specialId: String? = null,
        intensity: Float = 1f,
        wall: android.graphics.Bitmap? = null,
        zoom: Float = 1f,
        rasterB: android.graphics.Bitmap? = null,
        wallIntensity: Float = intensity,
        wallBlur: Float = 0f,
        specialArea: String = com.coloros16.liquidglass.engine.effect.EffectSettings.AREA_AUTO,
        aod: Boolean = false,
        refractionGear: Int = com.coloros16.liquidglass.engine.effect.LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
    ) {
        val next = EffectOverlayPolicy.strengthFor(alpha)
        if (effectId == id && effectSpecialId == specialId && effectSpecialArea == specialArea &&
            effectRefraction == refractionGear &&
            effectIntensity == intensity && effectWallIntensity == wallIntensity &&
            effectWallBlur == wallBlur &&
            effectWall === wall && effectRasterB === rasterB &&
            effectZoom == zoom && effectAod == aod &&
            EffectOverlayPolicy.sameAlpha(effectAlpha, next)
        ) return
        if (id != effectId || specialId != effectSpecialId) {
            effectLastDrawn = null
            effectLastDrawnTag = ""
            effectLastDrawnPz = 0
        }
        effectId = id
        effectSpecialId = specialId
        effectSpecialArea = specialArea
        effectRefraction = refractionGear
        effectIntensity = intensity
        effectWallIntensity = wallIntensity
        effectWallBlur = wallBlur
        effectWall = wall
        effectRasterB = rasterB
        effectZoom = zoom
        effectAod = aod
        effectAlpha = next
        if (specialId != EffectCatalog.LOCK_SP_DEPTH_3D) stopDepthSensor()
        invalidate()
    }

    /** 共享壁纸叠加开关：开时锁屏静止面画引擎效果帧，边内与其它面照旧走世界/效果层。 */
    fun bindSharedWallpaper(on: Boolean) {
        if (sharedWallpaper == on) return
        sharedWallpaper = on
        invalidate()
    }

    /** 新效果帧到达时只重绘真正在消费它的层。 */
    fun sharedWallpaperBound(): Boolean = sharedWallpaper

    /**
     * 世界层输入：样式契约 + 当前态/边/进度 + 息屏层透明度与自转角。
     *
     * spec 为 null 表示该样式无世界层（非 SCENE 类），本层只画遮罩与压暗。
     */
    fun bindWorld(
        spec: AodSceneSpec?,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        aodAlpha: Float,
        spinDeg: Float,
        allowDynamic: Boolean,
        colorMix: Float,
        tiltDeg: Float = 0f,
        wallpaperScale: Float = 1f,
        accent: Int = 0,
        api: XposedInterface? = null,
        useSystemWallpaper: Boolean = true,
        framePair: Boolean = false,
        cropX: Float = 0.5f,
        cropY: Float = 0.5f,
        cropSize: Float = 1f,
        cropAngle: Float = 0f,
        greeting: Boolean = false,
        fullWallpaper: Boolean = false,
    ) {
        // 同参重推不续帧：静止期宿主每次绘制都会重推一遍，值没变就不该再要一帧
        val changed = worldSpec !== spec || worldState != state || worldEdge != edge ||
            worldT != t || worldAodAlpha != aodAlpha || worldSpinDeg != spinDeg ||
            worldAllowDynamic != allowDynamic || worldColorMix != colorMix ||
            worldTiltDeg != tiltDeg || worldWallpaperScale != wallpaperScale ||
            worldAccent != accent || worldApi !== api ||
            worldUseSystemWallpaper != useSystemWallpaper || worldFramePair != framePair ||
            worldCropX != cropX || worldCropY != cropY ||
            worldCropSize != cropSize || worldCropAngle != cropAngle ||
            this.greeting != greeting || worldFullWallpaper != fullWallpaper
        if (spec?.moon != true || edge == null) moonTrack.reset()
        worldSpec = spec
        worldState = state
        worldEdge = edge
        worldT = t
        worldAodAlpha = aodAlpha
        worldSpinDeg = spinDeg
        worldAllowDynamic = allowDynamic
        worldColorMix = colorMix
        worldTiltDeg = tiltDeg
        worldWallpaperScale = wallpaperScale
        worldAccent = accent
        worldApi = api
        worldUseSystemWallpaper = useSystemWallpaper
        worldFramePair = framePair
        worldCropX = cropX
        worldCropY = cropY
        worldCropSize = cropSize
        worldCropAngle = cropAngle
        this.greeting = greeting
        worldFullWallpaper = fullWallpaper
        if (changed) invalidate()
    }

    /** 附加信息行开关：电量文本与通知图标，变了才重绘。 */
    fun bindInfoSwitches(battery: Boolean, notificationIcon: Boolean, scene: Boolean = false) {
        val changed = (battery != infoBattery || notificationIcon != infoNotificationIcon ||
            scene != infoScene).also {
            if (it) Lg.i(TAG, "stage-info-switches battery=$battery icon=$notificationIcon scene=$scene")
        }
        infoBattery = battery
        infoNotificationIcon = notificationIcon
        infoScene = scene
        if (changed) invalidate()
    }

    fun release() {
        // 只有真撤掉了东西才要一帧：清空态的重复撤离不该续帧
        val had = params != null || active || dim != 0f || effectId != null ||
            effectAlpha != 0f || worldSpec != null || worldDrawn || effectDrawnInWorld ||
            selfClock != null || greeting || sharedWallpaper
        params = null
        active = false
        dim = 0f
        effectId = null
        effectAlpha = 0f
        sharedWallpaper = false
        heldSurface = null
        heldEdge = null
        worldSpec = null
        moonTrack.reset()
        worldEdge = null
        worldAodAlpha = 0f
        worldDrawn = false
        worldApi = null
        worldFramePair = false
        contentAlpha = 1f
        veilOverHome = false
        selfClock = null
        AodInfoFeed.unobserve(onInfoChange)
        greeting = false
        lockLayoutAnchor = null
        aodStartX = Float.NaN
        aodStartY = Float.NaN
        aodStartScale = Float.NaN
        releaseLockLayout()
        releaseAodLayout()
        if (had) invalidate()
    }

    /**
     * 息屏自绘时钟：传 null 表示交回系统时钟。
     *
     * 姿态逐帧变才重绘；同一姿态重复推不续帧。
     */
    fun bindSelfClock(clock: SelfDrawnClock?) {
        val changed = clock == null && selfClock != null || clock != null && clock.differs(selfClock)
        val infoChanged = selfClock?.info != clock?.info
        selfClock = clock
        if (infoChanged) observeClockWeather()
        if (clock == null) {
            lockLayoutAnchor = null
            aodStartX = Float.NaN
            aodStartY = Float.NaN
            aodStartScale = Float.NaN
            releaseLockLayout()
        }
        if (changed) invalidate()
    }

    /** 自绘钟是否在场：系统锁屏钟的压制守卫按它判断，撤钟当帧就要放行。 */
    val selfClockBound: Boolean get() = selfClock != null
    val visibleClock: Boolean get() = (selfClock?.alpha ?: 0f) > 0.002f

    internal var unlockPaint = DirectUnlockPolicy.Paint.NORMAL
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** 当前绑定的自绘钟：上下文瞬时不可用时原样沿用，避免钟整颗消失。 */
    val boundSelfClock: SelfDrawnClock? get() = selfClock

    /**
     * 本层当前是否会画出像素：世界层、自绘钟、问候语、共享壁纸、效果任一在。
     *
     * 息屏根复位守卫据此决定要不要重压——只认自绘钟会漏掉「世界层在画但没有钟」的时刻。
     */
    val paintsPixels: Boolean
        get() = worldSpec != null || worldDrawn || selfClock != null || greeting ||
            sharedWallpaper || effectId != null

    /** 锁屏通知区顶部（本层画布坐标）：自绘时钟底边不得越过，否则压住通知。 */
    private var notifSafeTopPx = 0f

    /** 绑定通知安全线：0 表示未知/不启用，锁屏静止帧据此夹紧时钟。 */
    fun bindNotifSafeTop(topPx: Float) {
        val next = topPx.coerceAtLeast(0f)
        if (next == notifSafeTopPx) return
        notifSafeTopPx = next
        invalidate()
    }

    private var aodWidgets: LockWidgetLayer? = null
    private var clearance: AodContentPolicy.Snapshot? = null
    private var clearanceObserver: android.view.ViewTreeObserver? = null
    private val clearanceListener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        if (surface == SceneState.AOD && clearanceObserver != null) refreshAodClearance()
    }

    private fun refreshAodClearance() {
        val next = AodContentClearance.read(this)
        if (next == clearance) return
        clearance = next
        invalidate()
    }

    // 静止息屏仅在原生布局变更时重新量取可见内容。
    internal fun observeAodLayout(enabled: Boolean) {
        if (!enabled) {
            val old = clearanceObserver
            if (old != null && old.isAlive) old.removeOnGlobalLayoutListener(clearanceListener)
            clearanceObserver = null
            if (clearance != null) {
                clearance = null
                invalidate()
            }
            return
        }
        if (!isAttachedToWindow || clearanceObserver?.isAlive == true) return
        clearanceObserver = viewTreeObserver.also { it.addOnGlobalLayoutListener(clearanceListener) }
        refreshAodClearance()
    }

    internal fun bindAodWidgets(settings: LockLayoutSettings?, nameOf: (String) -> String = { it }) {
        if (settings == null) {
            val previous = aodWidgets ?: return
            aodWidgets = null
            previous.release()
            invalidate()
            return
        }
        val painter = aodWidgets ?: LockWidgetLayer(context).also {
            it.aodOwner = this
            aodWidgets = it
        }
        if (painter.bind(settings, false, nameOf)) invalidate()
    }

    internal fun releaseAodLayout() {
        observeAodLayout(false)
        bindAodWidgets(null)
    }

    private var lockWidgets: LockWidgetLayer? = null

    internal fun bindLockWidgets(target: LockWidgetLayer?, changed: Boolean = false) {
        if (target === lockWidgets && !changed) return
        lockWidgets = target
        invalidate()
    }

    private val layoutOwner = Any()
    private var lockLayoutAnchor: ClockAnchor? = null
    private var lockLayoutOffset = 0f
    private var lockLayoutTransition = false
    private val layoutPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 只撤本层写入的锁屏几何
    private fun releaseLockLayout() {
        lockWidgets = null
        if (ClockLayoutBridge.clear(layoutOwner)) KeyguardClockLayoutHook.requestLayout(null)
    }

    /** 边起点锚点（人像款息屏官方位）：边内从静止位起跑，首帧不得横跳。 */
    private var aodStartX = Float.NaN
    private var aodStartY = Float.NaN
    private var aodStartScale = Float.NaN

    // 边内锁定通知区终态，避免跟随时钟插值漂移
    fun bindLockLayoutAnchor(anchor: ClockAnchor?, offsetY: Float, transition: Boolean) {
        if (anchor == lockLayoutAnchor && offsetY == lockLayoutOffset && transition == lockLayoutTransition) return
        lockLayoutAnchor = anchor
        lockLayoutOffset = offsetY
        lockLayoutTransition = transition
        invalidate()
    }

    /** 绑定边起点几何；NaN 表示不启用（按姿态绘制）。 */
    fun bindAodStartAnchor(centerX: Float, centerY: Float, scale: Float) {
        if (sameFloat(centerX, aodStartX) && sameFloat(centerY, aodStartY) &&
            sameFloat(scale, aodStartScale)
        ) {
            return
        }
        aodStartX = centerX
        aodStartY = centerY
        aodStartScale = scale
        invalidate()
    }

    private fun sameFloat(a: Float, b: Float): Boolean = a == b || a.isNaN() && b.isNaN()

    /** 分钟文案按需重算：同一分钟内多帧共用；分钟换了才重排。 */
    private fun tickClockText() {
        val now = java.time.LocalDateTime.now()
        val minute = ClockText.minuteOf(now)
        if (minute == selfClockMinute) return
        selfClockMinute = minute
        selfClockTime = ClockText.time(now, DateFormat.is24HourFormat(context))
        selfClockDate = ClockText.date(now)
    }

    // 在锁屏终态计入附加行、拉伸、旋转和透视
    private fun lockHalfHeight(clock: SelfDrawnClock, anchor: ClockAnchor?, font: Float, hasInfo: Boolean): Float {
        val rotation = anchor?.rotationDeg ?: clock.rotationDeg
        val tilt = ClockPerspective.Tilt(
            anchor?.tiltX ?: clock.tiltX, anchor?.tiltY ?: clock.tiltY, anchor?.perspective ?: clock.perspective,
        )
        val width = if (rotation == 0f && tilt.identity) 0f else ClockGlyphPainter.measureTime(
            layoutPaint, font, selfClockTime, clock.timeTypeface, clock.letterSpacing,
            anchor?.stretchX ?: clock.stretchX,
        )[0]
        layoutPaint.typeface = clock.dateTypeface
        layoutPaint.textSize = font * ClockGlyphPainter.DATE_SIZE_RATIO
        val lastBaseline = font * ClockGlyphPainter.DATE_BASELINE_RATIO +
            if (hasInfo) layoutPaint.textSize * ClockGlyphPainter.INFO_LINE_RATIO else 0f
        val descent = maxOf(layoutPaint.descent(), layoutPaint.textSize * (1f - ClockGlyphPainter.INFO_ICON_BASELINE_RATIO))
        return ClockNotificationBounds.halfHeight(
            font, width, lastBaseline + descent, anchor?.stretchY ?: clock.stretchY, rotation, tilt,
        )
    }

    /** 时钟画在本层最上：世界层与压暗都已画完，系统时钟由挂载方置零。 */
    private fun drawSelfClock(canvas: Canvas, w: Float, h: Float) {
        val clock = selfClock ?: run {
            drawAodWidgets(canvas, w, h, 0f)
            return
        }
        val a = clock.alpha.coerceIn(0f, 1f)
        if (a <= 0.002f) {
            if (!lockLayoutTransition) releaseLockLayout()
            if (worldEdge == null) drawAodWidgets(canvas, w, h, 0f)
            return
        }
        tickClockText()
        val fontPx = ClockLayout.fontPx(w, h, clock.scale)
        if (fontPx <= 0f) return
        val portraitStyle = worldSpec?.portrait == true
        val portraitTopLeft = portraitStyle && worldEdge == null && worldState == SceneState.AOD
        var cx: Float
        var cy: Float
        if (portraitTopLeft) {
            val center = portraitClockCenter(fontPx, clock)
            cx = center[0]
            cy = center[1]
        } else {
            cx = clock.centerX * w
            cy = clock.centerY * h
        }
        // 人像款边内起点接息屏官方位：静止帧按实际字形量取居中，首帧不得横跳
        val edge = worldEdge
        if (!portraitTopLeft && portraitStyle && edge != null && edge.from == SceneState.AOD &&
            !aodStartX.isNaN()
        ) {
            val aodFont = ClockLayout.fontPx(w, h, aodStartScale)
            if (aodFont > 0f) {
                val start = portraitClockCenter(aodFont, clock)
                val keep = 1f - SystemSceneMotion.clockCurve(edge).map(worldT.coerceIn(0f, 1f))
                cx += (start[0] - aodStartX * w) * keep
                cy += (start[1] - aodStartY * h) * keep
            }
        }
        val infoExtra = AodInfoFeed.text(clock.info)
        val infoLine = if (infoBattery) AodInfoRow.text(AodBatteryState.percent, infoExtra) else infoExtra
        val aod = if (surface == SceneState.AOD) clearance else null
        val infoIcon = if (surface == SceneState.AOD && infoNotificationIcon && aod?.nativeNotifications != true)
            AodInfoIconState.icon else null
        val sceneCapsule = if (infoScene && surface == SceneState.AOD) AodSceneInfoFeed.capsule() else null
        var fitScale = 1f
        var widgetTop = 0f
        if (surface == SceneState.LOCK) {
            val target = if (lockLayoutTransition) lockLayoutAnchor else null
            val lockFont = if (target != null) ClockLayout.fontPx(w, h, target.scale) else fontPx
            val lockCy = if (target != null) (target.centerY + lockLayoutOffset) * h else cy
            val hasInfo = infoLine != null || infoIcon != null
            val lockHalf = lockHalfHeight(clock, target, lockFont, hasInfo)
            val safe = if (lockLayoutTransition || ClockLayoutBridge.isLayoutFollowing()) 0f else notifSafeTopPx
            val bottom = lockCy + lockHalf
            val headerBottom = lockWidgets?.arrange(w, h, bottom, safe) ?: bottom
            val changed = if (headerBottom > bottom) {
                ClockLayoutBridge.publish(lockCy - lockHalf, headerBottom, true, layoutOwner)
            } else {
                ClockLayoutBridge.publish(lockCy - lockHalf, lockCy + lockHalf, true, layoutOwner)
            }
            if (changed) {
                KeyguardClockLayoutHook.requestLayout(this)
            }
            if (!lockLayoutTransition && notifSafeTopPx > 0f && !ClockLayoutBridge.isLayoutFollowing() &&
                !KeyguardClockLayoutHook.waitingForLayout()
            ) {
                val blockBottom = cy + lockHalf
                if (blockBottom > notifSafeTopPx) cy -= blockBottom - notifSafeTopPx
                fitScale = LockHeaderLayout.clockScale(lockHalf, notifSafeTopPx)
                if (fitScale < 1f) cy = notifSafeTopPx * 0.5f
            }
        } else if (surface == SceneState.AOD && (aodWidgets != null || aod?.safeTop?.let { it > 0f } == true)) {
            val half = lockHalfHeight(clock, null, fontPx, infoLine != null || infoIcon != null || sceneCapsule != null)
            val limit = aod?.safeTop ?: 0f
            if (limit > 0f && cy + half > limit) {
                fitScale = LockHeaderLayout.clockScale(half, limit)
                cy = limit - half * fitScale
            }
            widgetTop = cy + half * fitScale
        }
        val layer = if (a < 0.999f) canvas.saveLayerAlpha(0f, 0f, w, h, (a * 255f).toInt()) else -1
        val rotated = if (clock.rotationDeg != 0f || fitScale != 1f) {
            canvas.save().also {
                canvas.scale(fitScale, fitScale, cx, cy)
                canvas.rotate(clock.rotationDeg, cx, cy)
            }
        } else {
            -1
        }
        fun glyphs(face: android.graphics.Typeface, weight: Float) {
            val save = if (weight >= .999f) -1 else canvas.saveLayerAlpha(0f, 0f, w, h, (weight * 255f).toInt())
            ClockGlyphPainter.draw(
                canvas, cx, cy, fontPx, selfClockTime, selfClockDate,
                clock.color, EditChromePainter.DATE_COLOR, face, clock.dateTypeface,
                clock.letterSpacing, clock.info, clockPaint, clockSubPaint, clockBounds, PAD_PX,
                clock.stretchX, clock.stretchY, infoLine, infoIcon, sceneCapsule,
                ClockPerspective.Tilt(clock.tiltX, clock.tiltY, clock.perspective),
                glass = glassOf(clock, fontPx, w, h),
                handPaint = clock.handPaint,
            )
            if (save >= 0) canvas.restoreToCount(save)
        }
        val other = clock.otherFace
        if (other == null || other === clock.timeTypeface) glyphs(clock.timeTypeface, 1f)
        else {
            glyphs(clock.timeTypeface, 1f - clock.otherWeight)
            glyphs(other, clock.otherWeight)
        }
        if (rotated >= 0) canvas.restoreToCount(rotated)
        if (layer >= 0) canvas.restoreToCount(layer)
        drawAodWidgets(canvas, w, h, widgetTop)
        logSelfClock(fontPx, cx, cy, a)
    }

    // 按息屏内容轨道淡入淡出，小组件不继承时钟自身的隐藏设置。
    private fun drawAodWidgets(canvas: Canvas, w: Float, h: Float, bottom: Float) {
        val painter = aodWidgets ?: return
        if (surface != SceneState.AOD) return
        val alpha = if (worldEdge == null) 1f else worldAodAlpha.coerceIn(0f, 1f) *
            if (worldSpec?.lens == true) SailLensMotion.aodWidgetVisibility(worldEdge, worldT, 1f) else 1f
        if (alpha <= .002f) return
        val saved = if (alpha < .999f) canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255).toInt()) else -1
        painter.drawAod(canvas, w, h, bottom, clearance?.safeTop ?: 0f, worldSpec?.superScene != null)
        if (saved >= 0) canvas.restoreToCount(saved)
    }

    /** 人像款时钟中心：官方左上布局按实际字形量取居中。 */
    private fun portraitClockCenter(fontPx: Float, clock: SelfDrawnClock): FloatArray {
        val measured = ClockGlyphPainter.measureTime(
            measurePaint, fontPx, selfClockTime, clock.timeTypeface,
            clock.letterSpacing, clock.stretchX,
        )
        return PortraitSource.clockCenterPx(
            context.resources.displayMetrics.density, measured[0], measured[1],
        )
    }

    /**
     * 个性文字款的息屏问候语：预览在息屏面画同一句，真机此前只有钟与天气。
     *
     * 只在息屏面出，字号/字距/位置取预览侧同一组值。
     */
    private fun drawGreeting(canvas: Canvas, w: Float, h: Float) {
        if (!greeting) return
        val face = heldSurface ?: surface
        if (face != SceneState.AOD) return
        val accent = if (worldAccent == 0) FALLBACK_GREETING_COLOR else worldAccent
        greetingPaint.typeface = android.graphics.Typeface.DEFAULT
        greetingPaint.textSize = 17f * resources.displayMetrics.scaledDensity
        greetingPaint.letterSpacing = 0.22f
        greetingPaint.textAlign = Paint.Align.CENTER
        greetingPaint.color = Color.argb(
            (0.78f * 255f).toInt(),
            Color.red(accent), Color.green(accent), Color.blue(accent),
        )
        // 防烧屏：问候语随息屏面一起纵向漂移，权重与挂机钟同源，边首尾不跳。
        val now = SystemClock.uptimeMillis()
        val drift = AodDrift.offsetY(now) * AodClockEntry.weightOf(worldEdge, worldT, worldState)
        // 局部编辑器写入的「文字」偏移：只叠在基位上，编辑态/非息屏面归零。
        val offset = greetingElementOffset(now)
        val cx = w / 2f + offset.dx * w
        val cy = h * 0.34f + drift * h + offset.dy * h
        val message = AodStageHook.greetingText
        greetingPainter.set(message)
        greetingPainter.draw(canvas, greetingPaint, w, cx, cy)
        if (now - greetingLoggedAt < FRAME_REVEAL_LOG_MS) return
        greetingLoggedAt = now
        Lg.i(
            TAG,
            "greeting-draw length=${message.length} cx=${"%.0f".format(cx)} cy=${"%.0f".format(cy)} " +
                "dy=${"%.4f".format(drift)} ox=${"%.4f".format(offset.dx)} " +
                "oy=${"%.4f".format(offset.dy)} api=${worldApi != null} " +
                "size=${"%.1f".format(greetingPaint.textSize)} face=$face",
        )
    }

    /** 问候语的元素偏移：按当前样式分键读，TTL 惰性缓存，跟时钟一样不吃跨进程逐帧读。 */
    private fun greetingElementOffset(now: Long): com.coloros16.liquidglass.engine.edit.ElementOffset {
        val zero = com.coloros16.liquidglass.engine.edit.ElementOffset.ZERO
        val a = worldApi ?: return zero
        val styleId = try {
            Prefs.read(a).getString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID)
                ?: Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        } catch (t: Throwable) {
            Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        }
        val cached = greetingOffsetCache
        if (cached != null && cached.first == styleId && now - greetingOffsetAt < 500L) {
            return cached.third
        }
        val off = try {
            ElementOffsetStore.read(
                Prefs.read(a),
                com.coloros16.liquidglass.engine.edit.EditSurface.AOD,
                styleId,
                com.coloros16.liquidglass.engine.edit.ElementLayout.TEXT,
            )
        } catch (t: Throwable) {
            zero
        }
        greetingOffsetCache = Triple(styleId, now, off)
        greetingOffsetAt = now
        return off
    }

    /**
     * 景深主体层：抠出的主体压在自绘时钟之上，只出锁屏面。
     *
     * 可见度跟时钟走：时钟淡出时主体一起退，解锁后不会孤零零留在桌面。
     */
    private fun drawSubject(canvas: Canvas, w: Float, h: Float) {
        val special = effectSpecialId
        val depth = special == EffectCatalog.LOCK_SP_DEPTH_3D
        if (special != EffectCatalog.LOCK_SP_BOKEH && !depth) {
            stopDepthSensor()
            return
        }
        val face = heldSurface ?: surface
        if (face != SceneState.LOCK) {
            stopDepthSensor()
            return
        }
        if (depth) ensureDepthSensor() else stopDepthSensor()
        // 全景款静止锁屏交回系统时钟（自绘钟不在场）时主体仍要画，强度取效果层当前值
        val clockAlpha = selfClock?.alpha?.coerceIn(0f, 1f) ?: 1f
        val a = (clockAlpha * effectAlpha).coerceIn(0f, 1f)
        if (!EffectOverlayPolicy.drawable(a)) {
            logSubjectSkip("alpha=${"%.3f".format(a)}")
            return
        }
        val bitmap = AodSubjectOverlay.peek(effectWall, width, height) ?: run {
            logSubjectSkip("bitmap-not-ready")
            return
        }
        // 主体层与壁纸底同框：取景按底图源尺寸算，327x720 与 540x1188 的取整差会让整层错位
        val srcW = effectWall?.width ?: bitmap.width
        val srcH = effectWall?.height ?: bitmap.height
        val box = BackdropFit.coverRect(w, h, srcW, srcH, effectZoom) ?: run {
            logSubjectSkip("no-fit")
            return
        }
        effectPaint.alpha = EffectOverlayPolicy.alphaByte(a)
        if (depth) {
            DepthParallaxRenderer.draw(canvas, bitmap, box, depthParallax.pose(), w, h, effectPaint)
        } else {
            rect.set(box[0], box[1], box[2], box[3])
            canvas.drawBitmap(bitmap, null, rect, effectPaint)
        }
        logSubjectDraw(a, bitmap, box)
    }

    /** 主体层实际落画的可见度与落位，用来和 skip 日志区分「画了」与「没画」。 */
    private fun logSubjectDraw(alpha: Float, bitmap: android.graphics.Bitmap, box: FloatArray) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - subjectDrawLoggedAt < FRAME_REVEAL_LOG_MS) return
        subjectDrawLoggedAt = now
        Lg.i(
            TAG,
            "subject-draw a=${"%.2f".format(alpha)} src=${bitmap.width}x${bitmap.height} " +
                "box=${"%.0f".format(box[2] - box[0])}x${"%.0f".format(box[3] - box[1])}",
        )
    }

    /** 主体层没画的原因诊断：掩码未就绪与可见度为 0 必须能分开。 */
    private fun logSubjectSkip(reason: String) {
        val now = android.os.SystemClock.uptimeMillis()
        if (reason == subjectSkipReason && now - subjectSkipLoggedAt < FRAME_REVEAL_LOG_MS) return
        subjectSkipReason = reason
        subjectSkipLoggedAt = now
        Lg.i(TAG, "subject-skip reason=$reason sp=$effectSpecialId")
    }

    /**
     * 玻璃字着色器：底图按画布尺寸取样，同一底图 / 尺寸 / 染色只建一次。
     *
     * 无底图（桌面壁纸未解码、照片未就绪）返回 null，时钟退回普通文字。
     */
    private fun glassOf(clock: SelfDrawnClock, fontPx: Float, w: Float, h: Float): ClockGlass? {
        val backdrop = clock.glassBackdrop?.takeIf { !it.isRecycled } ?: return null
        val tint = ClockGlassShader.tintOf(clock.color, clock.glassTint)
        return ClockGlassShader.glassOf(backdrop, w, h, tint, fontPx)
    }

    private fun logSelfClock(fontPx: Float, cx: Float, cy: Float, alpha: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - selfClockLoggedAt < 2000L) return
        selfClockLoggedAt = now
        val glass = selfClock?.glassBackdrop != null
        // sy=本层在屏幕上的 y：与层内 cy 一起，才能分辨「层被宿主移动」与「画了别的钟」。
        val loc = IntArray(2)
        runCatching { getLocationOnScreen(loc) }
        // 字型/拉伸实测：tw=该字型按本帧字号量出的文本宽，和实际占屏宽对不上就是变换在缩放。
        val c = selfClock
        val tf = c?.timeTypeface
        val tw = if (c == null) 0f else Paint().apply {
            textSize = fontPx
            typeface = tf
            letterSpacing = c.letterSpacing
            textScaleX = if (c.stretchX > 0f) c.stretchX else 1f
        }.measureText(selfClockTime)
        Lg.i(
            TAG,
            "self-clock font=${"%.1f".format(fontPx)} cx=${"%.1f".format(cx)} cy=${"%.1f".format(cy)} " +
                "sy=${loc[1]} a=${"%.2f".format(alpha)} glass=$glass tint=${c?.glassTint} " +
                "tw=${"%.1f".format(tw)} sx=${"%.3f".format(c?.stretchX ?: 0f)} " +
                "syt=${"%.3f".format(c?.stretchY ?: 0f)} ty=${"%.1f".format(c?.tiltY ?: 0f)} " +
                "minute=$selfClockMinute text=$selfClockTime",
        )
    }

    private val onInfoChange: () -> Unit = { invalidate() }

    private fun observeClockWeather() {
        if (isAttachedToWindow && selfClock?.info == com.coloros16.liquidglass.engine.edit.ClockInfo.WEATHER) {
            AodInfoFeed.observe(context, onInfoChange)
        } else {
            AodInfoFeed.unobserve(onInfoChange)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        selfClockMinute = Long.MIN_VALUE
        AodBatteryState.ensure(context)
        AodBatteryState.changes.add(onInfoChange)
        observeClockWeather()
        if (tickReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                selfClockMinute = Long.MIN_VALUE
                if (selfClock != null || aodWidgets != null) invalidate()
            }
        }
        tickReceiver = receiver
        runCatching {
            val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_LOCALE_CHANGED)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        }.onFailure {
            tickReceiver = null
            Lg.i(TAG, "self-clock tick receiver unavailable ${it.javaClass.simpleName}")
        }
    }

    override fun onDetachedFromWindow() {
        AodBatteryState.changes.remove(onInfoChange)
        AodInfoFeed.unobserve(onInfoChange)
        releaseLockLayout()
        releaseAodLayout()
        tickReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        tickReceiver = null
        stopDepthSensor()
        super.onDetachedFromWindow()
    }

    private var curtainCovered = false

    internal fun bindCurtainCovered(covered: Boolean) {
        if (curtainCovered == covered) return
        curtainCovered = covered
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (bouncerVeil) {
            // 密码盘在层之上：这里只压暗背景，自绘钟/效果贴图不再出像素
            fill.style = Paint.Style.FILL
            fill.color = BOUNCER_VEIL_COLOR
            canvas.drawRect(0f, 0f, w, h, fill)
            if (veilLoggedAt == 0L) {
                veilLoggedAt = android.os.SystemClock.uptimeMillis()
                Lg.i(TAG, "bouncer-veil draw ${w.toInt()}x${h.toInt()} a=${android.graphics.Color.alpha(BOUNCER_VEIL_COLOR)}")
            }
            return
        }
        if (curtainCovered) return
        // 直达桌面的独立窗只交接已显示的时钟，不再铺底。
        when (unlockPaint) {
            DirectUnlockPolicy.Paint.HIDDEN -> return
            DirectUnlockPolicy.Paint.CLOCK_ONLY -> {
                drawSelfClock(canvas, w, h)
                return
            }
            DirectUnlockPolicy.Paint.NORMAL -> Unit
        }
        if (!WorldDrawPolicy.allowPaint(active, surface)) {
            // 锁屏/桌面面静止期整层透明：效果贴图与整屏压暗同样会盖住系统内容。
            // 自绘时钟不在门内——它替换的就是系统时钟，静止期必须继续出像素。
            if (worldDrawn) {
                worldDrawn = false
                Lg.i(TAG, "world gated off active=$active surface=$surface")
            }
            effectDrawnInWorld = false
            if (sharedWallpaper && surface == SceneState.LOCK) {
                drawSharedWallpaper(canvas, w, h)
            }
            drawGreeting(canvas, w, h)
            drawSelfClock(canvas, w, h)
            drawSubject(canvas, w, h)
            return
        }
        val content = if (contentAlpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (contentAlpha * 255f).toInt())
        } else {
            -1
        }
        // 黑底必须跟内容一起淡：铺在层外时整条边都是不透明黑，桌面被压黑再突然露出
        if (veilOverHome) {
            fill.style = Paint.Style.FILL
            fill.color = android.graphics.Color.BLACK
            canvas.drawRect(0f, 0f, w, h, fill)
        }
        drawContent(canvas, w, h)
        if (content >= 0) canvas.restoreToCount(content)
        drawGreeting(canvas, w, h)
        drawSelfClock(canvas, w, h)
        drawSubject(canvas, w, h)
    }

    /**
     * 3D 景深只在本层可见时监听陀螺仪：事件驱动，静止时不出帧。
     *
     * 时间戳换算交给引擎，本层只按 30fps 节流重绘并留一条姿态诊断。
     */
    private fun ensureDepthSensor() {
        if (depthSensor != null) return
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: run {
            logDepth("sensor-service-absent")
            return
        }
        val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: run {
            logDepth("gyro-absent")
            return
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!depthParallax.onGyro(event.values, event.timestamp)) return
                val now = SystemClock.uptimeMillis()
                if (now - depthInvalidateAt < 33L) return
                depthInvalidateAt = now
                invalidate()
                if (now - depthLogAt >= 1000L) {
                    depthLogAt = now
                    val pose = depthParallax.pose()
                    Lg.i(
                        TAG,
                        "depth-parallax dx=${"%.3f".format(pose.dx)} dy=${"%.3f".format(pose.dy)} " +
                            "s=${"%.3f".format(pose.scale)}",
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val ok = runCatching {
            manager.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME, Handler(Looper.getMainLooper()))
        }.getOrDefault(false)
        if (!ok) {
            logDepth("register-denied")
            return
        }
        depthSensor = listener
        depthSensorManager = manager
        depthParallax.reset()
        logDepth("on")
    }

    private fun stopDepthSensor() {
        val listener = depthSensor ?: return
        depthSensor = null
        runCatching { depthSensorManager?.unregisterListener(listener) }
        depthSensorManager = null
        depthParallax.reset()
        logDepth("off")
    }

    private fun logDepth(msg: String) {
        val now = SystemClock.uptimeMillis()
        if (now - depthStateLogAt < 2000L && depthStateLogAt != 0L) return
        depthStateLogAt = now
        Lg.i(TAG, "depth-sensor $msg")
    }

    /** 世界层与压暗：内容透明度只包这一段，钟在调用方层外画。 */
    private fun drawContent(canvas: Canvas, w: Float, h: Float) {
        exitFade.clearFrame()
        val world = drawWorld(canvas, w, h)
        // 淡出期请求下一帧；本机舞台以泵驱绘制为主，这里只作兜底。
        if (exitFade.active) postInvalidate()
        if (!effectDrawnInWorld) drawEffect(canvas, w, h)
        effectDrawnInWorld = false
        val p = params
        if (!active || p == null) {
            if (WorldMaskPolicy.dimDrawable(world, maskByFrame = false, veilDrawn = false)) {
                drawDim(canvas, w, h)
            }
            return
        }

        val veil = WorldMaskPolicy.veilDrawable(
            world, p.maskEnabled, MaskGeometry.drawable(p.maskRadius), p.maskByFrame,
        )
        if (p.maskByFrame) {
            logFrameReveal()
        } else if (veil) {
            drawRevealDim(canvas, w, h, p)
        } else if (world && p.maskEnabled) {
            logWorldOwnsMask()
        }
        if (WorldMaskPolicy.dimDrawable(world, p.maskByFrame, veil)) {
            drawDim(canvas, w, h)
        }
    }

    /**
     * 世界层优先：画成功时它自带压暗，本层不再叠一层（否则双倍压暗）。
     *
     * 分支优先级 镜片 → 照片类 → 程序化天空；三者都不适用则返回 false 走遮罩+压暗路径。
     */
    private fun drawWorld(canvas: Canvas, w: Float, h: Float): Boolean {
        if (worldFullWallpaper) {
            // 先壁纸后压暗、玻璃叠在压暗之后：与 alive「壁纸先变暗、玻璃再叠」同序。
            val base = AodWorldLayer.drawFullWallpaperBase(
                canvas, w, h, dim, worldWallpaperScale,
            )
            paintEffectInsideWorld(canvas, w, h)
            if (!worldDrawn) {
                worldDrawn = true
                Lg.i(TAG, "world branch drawn=true fullWallpaper base=$base state=$worldState")
            }
            return true
        }
        val spec = worldSpec ?: return false
        val drawn = if (spec.superScene != null) {
            AodWorldLayer.drawMoon(
                canvas, w, h, worldAodAlpha, dim, worldState, worldEdge, worldT,
                worldMoonLockIndex, worldMoonHomeIndex, moonTrack, spec.superScene,
            )
        } else if (spec.moon) {
            AodWorldLayer.drawWallpaperOrMoon(
                canvas, w, h, worldAodAlpha, dim, worldWallpaperScale,
                state = worldState, edge = worldEdge, t = worldT,
                lockIndex = worldMoonLockIndex, homeIndex = worldMoonHomeIndex, track = moonTrack,
                onWallpaperReady = { postInvalidate() },
            )
        } else if (spec.portrait) {
            AodWorldLayer.drawPortrait(
                canvas, w, h, worldState, worldEdge, worldT, dim,
                useSystemWallpaper = worldUseSystemWallpaper,
                onBackdrop = { paintEffectInsideWorld(canvas, w, h) },
            )
        } else when (
            SkyBranchPolicy.branchOf(spec.lens, spec.photo != null, spec.sky, spec.handPaintStyle)
        ) {
            SkyBranchPolicy.Branch.LENS -> AodWorldLayer.drawLens(
                canvas, w, h, spec, worldState, worldEdge, worldT, dim,
                worldAodAlpha, exitFade, worldSpinDeg, worldAllowDynamic, worldColorMix,
                wallpaperScale = worldWallpaperScale,
                useSystemWallpaper = worldUseSystemWallpaper,
                onBackdrop = { paintEffectInsideWorld(canvas, w, h) },
            )
            SkyBranchPolicy.Branch.PHOTO -> AodWorldLayer.drawPhoto(
                canvas, w, h, spec, worldState, worldEdge, worldT, dim,
                worldWallpaperScale, worldAccent, worldTiltDeg, worldApi,
                useSystemWallpaper = worldUseSystemWallpaper,
                framePair = worldFramePair,
                cropX = worldCropX,
                cropY = worldCropY,
                cropSize = worldCropSize,
                cropAngle = worldCropAngle,
                onBackdrop = { paintEffectInsideWorld(canvas, w, h) },
            ) { postInvalidate() }
            SkyBranchPolicy.Branch.HANDPAINT -> AodWorldLayer.drawHandPaint(
                canvas, w, h, spec, worldState, worldEdge, worldT, dim, worldAodAlpha,
                wallpaperScale = worldWallpaperScale,
                useSystemWallpaper = worldUseSystemWallpaper,
                onBackdrop = { paintEffectInsideWorld(canvas, w, h) },
            ) {
                postInvalidate()
                // 静止态里重放刚起步时，系统侧没有任何帧在跑，必须请挂载方武装静止帧回调
                if (worldState == SceneState.AOD && worldEdge == null) stillReplayWake?.invoke(this)
            }
            SkyBranchPolicy.Branch.SKY -> drawSky(canvas, w, h, spec)
            SkyBranchPolicy.Branch.NONE -> false
        }
        if (drawn != worldDrawn) {
            worldDrawn = drawn
            Lg.i(
                TAG,
                "world branch drawn=$drawn lens=${spec.lens} photo=${spec.photo != null} " +
                    "sky=${spec.sky} handpaint=${spec.handPaintStyle} portrait=${spec.portrait} " +
                    "moon=${spec.moon} state=$worldState",
            )
        }
        return drawn
    }

    /** 世界层刚铺完壁纸底时插效果层：与预览同序（底 → 效果 → 模糊转清晰 → 压暗 → 内容）。 */
    private fun paintEffectInsideWorld(canvas: Canvas, w: Float, h: Float) {
        drawEffect(canvas, w, h, "world")
        effectDrawnInWorld = true
    }

    /** 程序化天空：求值走共用引擎，产出条数逐帧记诊断，条数为 0 也能分辨原因。 */
    private fun drawSky(canvas: Canvas, w: Float, h: Float, spec: AodSceneSpec): Boolean {
        val drawn = AodSkyRenderer.draw(
            canvas, w, h, spec.contract, worldState, worldEdge, worldT,
            worldAodAlpha, worldWallpaperScale, dim,
            resources.displayMetrics.density, skyCounts,
        )
        logSkyCounts()
        return drawn
    }

    private fun logSkyCounts() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - skyLoggedAt < FRAME_REVEAL_LOG_MS) return
        skyLoggedAt = now
        Lg.i(
            TAG,
            "world-sky stars=${skyCounts.stars} cloudBack=${skyCounts.cloudsBack} " +
                "cloudFront=${skyCounts.cloudsFront} moon=${skyCounts.moon} craters=${skyCounts.craters} " +
                "light=${"%.2f".format(skyCounts.light)} cam=${"%.3f".format(skyCounts.cameraX)},${"%.3f".format(skyCounts.cameraY)}",
        )
    }

    /** 世界层自带压暗：几何遮罩让位，节流一条诊断说明为何不画遮罩。 */
    private fun logWorldOwnsMask() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - worldMaskLoggedAt < FRAME_REVEAL_LOG_MS) return
        worldMaskLoggedAt = now
        Lg.i(TAG, "mask by world: geometry veil skipped, world layer already paints dim")
    }

    /** 色键帧承担揭开：本层不画几何遮罩，节流一条诊断说明形状来自素材。 */
    private fun logFrameReveal() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - frameRevealLoggedAt < FRAME_REVEAL_LOG_MS) return
        frameRevealLoggedAt = now
        Lg.i(TAG, "mask by frame: geometry veil skipped, reveal comes from chromakey G channel")
    }

    /** 效果叠加层压在遮罩与压暗之下，取景与壁纸底同框（同 zoom），可见度独立于锁屏层。 */
    private fun drawEffect(canvas: Canvas, w: Float, h: Float, where: String = "outer") {
        val id = effectId
        if (!EffectOverlayPolicy.hasDrawableSlot(id, effectSpecialId)) return
        if (!EffectOverlayPolicy.drawable(effectAlpha)) {
            logEffectSkip(where, "alpha=${"%.3f".format(effectAlpha)}")
            return
        }
        val pz = EffectOverlayPolicy.patternZoom(effectZoom)
        val pzKey = (pz * 1000f).toInt()
        val tag = "$id|$effectSpecialId|${width}x$height"
        val exact = AodEffectOverlay.peek(
            id, effectSpecialId, effectWallIntensity, effectWall, width, height, effectRasterB,
            specialIntensity = effectIntensity, wallBlur = effectWallBlur,
            specialArea = effectSpecialArea, aod = effectAod,
            patternZoom = pz, refractionGear = effectRefraction,
        )
        val local = exact ?: effectLastDrawn?.takeIf {
            effectLastDrawnTag == tag && effectLastDrawnPz == pzKey && !it.isRecycled
        }
        val bitmap = local ?: AodEffectOverlay.peekSameEffect(
            id, effectSpecialId, width, height,
            patternZoom = pz,
        )
        if (bitmap == null) {
            logEffectSkip(where, "bitmap-not-ready id=$id")
            return
        }
        val box = BackdropFit.coverRect(w, h, bitmap.width, bitmap.height, effectZoom)
        if (box == null) {
            logEffectNoFit(where)
            return
        }
        effectPaint.alpha = EffectOverlayPolicy.alphaByte(effectAlpha)
        rect.set(box[0], box[1], box[2], box[3])
        AodEffectOverlay.draw(canvas, bitmap, rect, effectPaint)
        if (exact != null) {
            effectLastDrawn = exact
            effectLastDrawnTag = tag
            effectLastDrawnPz = pzKey
        }
        val source = when {
            exact != null -> "exact"
            local != null -> "local"
            else -> "fallback"
        }
        logEffectFit(w, h, box, where, source)
    }

    /**
     * 共享壁纸的锁屏效果帧：帧由壁纸引擎按当前槽位构建，桌面侧仍画原图。
     *
     * 已发布帧不再回收，这里只读不持有生命周期；新帧由引擎回调触发重绘。
     */
    private fun drawSharedWallpaper(canvas: Canvas, w: Float, h: Float) {
        if (!EffectOverlayPolicy.drawable(effectAlpha)) {
            logSharedFrame("skip alpha=${"%.3f".format(effectAlpha)}")
            return
        }
        val bitmap = WallpaperEffectHook.latestFrame() ?: run {
            logSharedFrame("frame-not-ready")
            return
        }
        val box = BackdropFit.coverRect(w, h, bitmap.width, bitmap.height, 1f) ?: run {
            logSharedFrame("nofit ${bitmap.width}x${bitmap.height}")
            return
        }
        effectPaint.alpha = EffectOverlayPolicy.alphaByte(effectAlpha)
        rect.set(box[0], box[1], box[2], box[3])
        AodEffectOverlay.draw(canvas, bitmap, rect, effectPaint)
        logSharedFrame(
            "draw ${bitmap.width}x${bitmap.height} a=${"%.3f".format(effectAlpha)} " +
                "dst=${"%.1f".format(box[0])},${"%.1f".format(box[1])}",
        )
    }

    private fun logSharedFrame(msg: String) {
        val now = SystemClock.uptimeMillis()
        if (now - sharedFrameLoggedAt < FRAME_REVEAL_LOG_MS) return
        sharedFrameLoggedAt = now
        Lg.i(TAG, "shared-wallpaper $msg")
    }

    /** 取景与可见度诊断：能看出效果层与壁纸底是否同框、这一帧叠了多少、插在哪一序位。 */
    private fun logEffectFit(w: Float, h: Float, box: FloatArray, where: String, source: String) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - effectFitLoggedAt < FRAME_REVEAL_LOG_MS) return
        effectFitLoggedAt = now
        Lg.i(
            TAG,
            "effect-fit where=$where id=$effectId sp=$effectSpecialId zoom=${"%.3f".format(effectZoom)} a=${"%.3f".format(effectAlpha)} " +
                "src=$source dst=${"%.1f".format(box[0])},${"%.1f".format(box[1])}," +
                "${"%.1f".format(box[2])},${"%.1f".format(box[3])} view=${"%.0f".format(w)}x${"%.0f".format(h)}",
        )
    }

    private fun logEffectNoFit(where: String) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - effectFitLoggedAt < FRAME_REVEAL_LOG_MS) return
        effectFitLoggedAt = now
        Lg.i(TAG, "effect-nofit where=$where id=$effectId zoom=$effectZoom 尺寸未就绪，本帧不画效果层")
    }

    /** 效果层没画的原因诊断：可见度为 0 与素材未就绪必须能分开。 */
    private fun logEffectSkip(where: String, reason: String) {
        val now = android.os.SystemClock.uptimeMillis()
        if (reason == effectSkipReason && now - effectSkipLoggedAt < FRAME_REVEAL_LOG_MS) return
        effectSkipReason = reason
        effectSkipLoggedAt = now
        Lg.i(TAG, "effect-skip where=$where reason=$reason")
    }

    /** 遮罩羽化诊断：画法、形状与内外径决定压暗的实际观感，早退时也要能分辨原因。 */
    private fun logMaskVeil(
        mode: FeatherPainter.Mode,
        p: TransitionParams,
        inner: Float,
        outer: Float,
        alpha: Float,
        reason: String,
    ) {
        val now = android.os.SystemClock.uptimeMillis()
        val key = "$mode|${p.maskShape}|$reason"
        if (key == maskVeilKey && now - maskVeilLoggedAt < MASK_VEIL_LOG_MS) return
        maskVeilKey = key
        maskVeilLoggedAt = now
        Lg.i(
            TAG,
            "mask-veil mode=$mode shape=${p.maskShape} reason=$reason " +
                "r=${"%.1f".format(p.maskRadius)} feather=${"%.1f".format(p.maskFeather)} " +
                "inner=${"%.1f".format(inner)} outer=${"%.1f".format(outer)} " +
                "dim=${"%.2f".format(dim)} a=${"%.2f".format(alpha)}",
        )
    }

    /**
     * 揭开边的压暗分层：全区铺两态中较浅的基线，差额叠在较深的一侧。
     *
     * 区外保持源态、区内直接取目标态，末帧与目标静止态同亮度；
     * 边未知时退回旧的「外侧一层」画法。
     */
    private fun drawRevealDim(canvas: Canvas, w: Float, h: Float, p: TransitionParams) {
        val edge = worldEdge
        if (edge == null || !RevealDimPolicy.applies(edge)) {
            drawMaskOutside(canvas, w, h, p, dim)
            return
        }
        val src = SystemSceneMotion.dimOf(edge.from)
        val dst = SystemSceneMotion.dimOf(edge.to)
        val base = RevealDimPolicy.base(src, dst)
        val extra = RevealDimPolicy.extra(src, dst)
        val inside = RevealDimPolicy.extraInside(src, dst)
        drawDimAlpha(canvas, w, h, base)
        if (inside) {
            drawMaskInside(canvas, w, h, p, extra)
        } else {
            drawMaskOutside(canvas, w, h, p, extra)
        }
        logMaskSplit(p, src, dst, base, extra, inside)
    }

    /** 分层压暗诊断：两侧目标值与实际绘制值必须能一眼对上。 */
    private fun logMaskSplit(
        p: TransitionParams,
        src: Float,
        dst: Float,
        base: Float,
        extra: Float,
        inside: Boolean,
    ) {
        val now = android.os.SystemClock.uptimeMillis()
        val key = "split|${p.maskShape}|$inside"
        if (key == maskSplitKey && now - maskSplitLoggedAt < MASK_VEIL_LOG_MS) return
        maskSplitKey = key
        maskSplitLoggedAt = now
        Lg.i(
            TAG,
            "mask-split src=${"%.2f".format(src)} dst=${"%.2f".format(dst)} " +
                "base=${"%.2f".format(base)} extra=${"%.2f".format(extra)} " +
                "side=${if (inside) "in" else "out"}",
        )
    }

    /**
     * 遮罩外侧压暗：形状内透明，外侧按羽化过渡到 [alpha]。
     *
     * 用径向渐变近似羽化，避免整屏 saveLayer 的开销。
     */
    private fun drawMaskOutside(canvas: Canvas, w: Float, h: Float, p: TransitionParams, alpha: Float) {
        val cx = p.maskCenterX
        val cy = p.maskCenterY
        val outer = MaskGeometry.featherOuterPx(p.maskRadius, p.maskFeather)
        val inner = MaskGeometry.featherInnerPx(p.maskRadius, p.maskFeather)
        val mode = FeatherPainter.mode(p.maskShape, p.maskRadius, p.maskFeather)
        if (outer <= 0f) {
            logMaskVeil(mode, p, inner, outer, alpha, "outer<=0")
            return
        }

        val veil = Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), 0, 0, 0)
        fill.style = Paint.Style.FILL
        logMaskVeil(mode, p, inner, outer, alpha, "outside")
        when (mode) {
            FeatherPainter.Mode.RADIAL -> {
                val stop = FeatherPainter.radialStop(p.maskRadius, p.maskFeather)
                fill.shader = RadialGradient(
                    cx, cy, outer,
                    intArrayOf(0x00000000, 0x00000000, veil),
                    floatArrayOf(0f, stop, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fill)
                fill.shader = null
                return
            }

            FeatherPainter.Mode.PATH_RING -> {
                drawFeatherRing(canvas, w, h, p, veil)
                return
            }

            FeatherPainter.Mode.NONE -> Unit
        }

        maskPath.reset()
        maskPath.fillType = Path.FillType.EVEN_ODD
        maskPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        addShape(maskPath, p.maskShape, cx, cy, outer, w, h)
        fill.shader = null
        fill.color = veil
        canvas.drawPath(maskPath, fill)
    }

    /**
     * 遮罩内侧压暗：形状内按羽化过渡到 [alpha]，外沿之外透明。
     *
     * 与外侧互为镜像，供「目标更深」的揭开边使用。
     */
    private fun drawMaskInside(canvas: Canvas, w: Float, h: Float, p: TransitionParams, alpha: Float) {
        val outer = MaskGeometry.featherOuterPx(p.maskRadius, p.maskFeather)
        val inner = MaskGeometry.featherInnerPx(p.maskRadius, p.maskFeather)
        val mode = FeatherPainter.mode(p.maskShape, p.maskRadius, p.maskFeather)
        if (outer <= 0f) {
            logMaskVeil(mode, p, inner, outer, alpha, "inside outer<=0")
            return
        }

        val veil = Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), 0, 0, 0)
        fill.style = Paint.Style.FILL
        logMaskVeil(mode, p, inner, outer, alpha, "inside")
        when (mode) {
            FeatherPainter.Mode.RADIAL -> {
                val stop = FeatherPainter.radialStop(p.maskRadius, p.maskFeather)
                fill.shader = RadialGradient(
                    p.maskCenterX, p.maskCenterY, outer,
                    intArrayOf(veil, veil, 0x00000000),
                    floatArrayOf(0f, stop, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fill)
                fill.shader = null
                return
            }

            FeatherPainter.Mode.PATH_RING -> {
                drawFeatherRingInside(canvas, w, h, p, veil)
                return
            }

            FeatherPainter.Mode.NONE -> Unit
        }

        fill.shader = null
        fill.color = veil
        maskPath.reset()
        maskPath.fillType = Path.FillType.WINDING
        addShape(maskPath, p.maskShape, p.maskCenterX, p.maskCenterY, outer, w, h)
        canvas.drawPath(maskPath, fill)
    }

    /**
     * 非圆形羽化：由内向外逐层画轮廓差集，每层不透明度按 smoothstep 递增。
     *
     * 径向渐变会把方角画成圆弧，故圆角矩形必须走路径。
     */
    private fun drawFeatherRing(canvas: Canvas, w: Float, h: Float, p: TransitionParams, veil: Int) {
        val inner = MaskGeometry.featherInnerPx(p.maskRadius, p.maskFeather)
        val outer = MaskGeometry.featherOuterPx(p.maskRadius, p.maskFeather)
        val steps = FeatherPainter.RING_STEPS
        val baseAlpha = Color.alpha(veil)
        fill.shader = null
        for (i in steps - 1 downTo 0) {
            val step = FeatherPainter.ringStep(i, steps)
            val r = inner + (outer - inner) * step[0]
            val a = (baseAlpha * step[1]).toInt().coerceIn(0, 255)
            if (a <= 0) continue
            maskPath.reset()
            maskPath.fillType = Path.FillType.EVEN_ODD
            maskPath.addRect(0f, 0f, w, h, Path.Direction.CW)
            addShape(maskPath, p.maskShape, p.maskCenterX, p.maskCenterY, r, w, h)
            fill.color = Color.argb(a, 0, 0, 0)
            canvas.drawPath(maskPath, fill)
        }
    }

    /**
     * 非圆形内侧羽化：由外向内逐层画整块轮廓，每层不透明度按累计值反解。
     *
     * 与外侧环带互补，中心达到 [veil] 的满值、外沿归零。
     */
    private fun drawFeatherRingInside(canvas: Canvas, w: Float, h: Float, p: TransitionParams, veil: Int) {
        val inner = MaskGeometry.featherInnerPx(p.maskRadius, p.maskFeather)
        val outer = MaskGeometry.featherOuterPx(p.maskRadius, p.maskFeather)
        val steps = FeatherPainter.RING_STEPS
        val baseAlpha = Color.alpha(veil)
        fill.shader = null
        maskPath.fillType = Path.FillType.WINDING
        for (i in steps - 1 downTo 0) {
            val step = FeatherPainter.ringStepInside(i, steps)
            val r = inner + (outer - inner) * step[0]
            val a = (baseAlpha * step[1]).toInt().coerceIn(0, 255)
            if (a <= 0) continue
            maskPath.reset()
            maskPath.fillType = Path.FillType.WINDING
            addShape(maskPath, p.maskShape, p.maskCenterX, p.maskCenterY, r, w, h)
            fill.color = Color.argb(a, 0, 0, 0)
            canvas.drawPath(maskPath, fill)
        }
    }

    /** 按形状往路径里加轮廓；半径语义与硬边分支一致。 */
    private fun addShape(path: Path, shape: MaskShape, cx: Float, cy: Float, r: Float, w: Float, h: Float) {
        when (shape) {
            MaskShape.CIRCLE -> path.addCircle(cx, cy, r, Path.Direction.CW)
            MaskShape.ROUNDED_RECT -> {
                val e = MaskGeometry.roundedRectHalfExtents(r, w, h)
                val corner = MaskGeometry.roundedRectCornerPx(r, minOf(w, h))
                rect.set(cx - e[0], cy - e[1], cx + e[0], cy + e[1])
                path.addRoundRect(rect, corner, corner, Path.Direction.CW)
            }
        }
    }

    private fun drawDim(canvas: Canvas, w: Float, h: Float) {
        drawDimAlpha(canvas, w, h, dim)
    }

    /** 整屏压暗：调用方给最终叠加值，本层不再乘系数。 */
    private fun drawDimAlpha(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        if (a <= 0) return
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.argb(a, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, fill)
    }

    private companion object {
        const val TAG = "LgAodLayer"
        const val FRAME_REVEAL_LOG_MS = 2000L
        const val MASK_VEIL_LOG_MS = 400L
        const val PAD_PX = 0f
        val FALLBACK_GREETING_COLOR = 0xFFA9D3C2.toInt()
        /** 解锁界面背景压暗：35% 黑，键盘区可读又不至于把壁纸压死。 */
        const val BOUNCER_VEIL_COLOR = 0x59000000

    }
}
