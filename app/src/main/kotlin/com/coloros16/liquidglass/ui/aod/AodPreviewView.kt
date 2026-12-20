package com.coloros16.liquidglass.ui.aod

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.config.EffectConfigStore
import com.coloros16.liquidglass.config.ElementOffsetStore
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.AodBodyScene
import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.AodClockVisibility
import com.coloros16.liquidglass.engine.AodDrift
import com.coloros16.liquidglass.engine.AodMotionWindow
import com.coloros16.liquidglass.engine.AodSpinGate
import com.coloros16.liquidglass.engine.BackdropFit
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.engine.BrightnessGrid
import com.coloros16.liquidglass.engine.ClockAnchor
import com.coloros16.liquidglass.engine.ContentAnchor
import com.coloros16.liquidglass.engine.HandPaintLayout
import com.coloros16.liquidglass.engine.ClockAnchorMapper
import com.coloros16.liquidglass.engine.ClockStateMachine
import com.coloros16.liquidglass.engine.ContentLayerConfig
import com.coloros16.liquidglass.engine.Easing
import com.coloros16.liquidglass.engine.EffectOverlayPolicy
import com.coloros16.liquidglass.engine.effect.DepthParallaxMotion
import com.coloros16.liquidglass.engine.effect.GlassWeakPolicy
import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import com.coloros16.liquidglass.engine.effect.RasterAngleSpring
import com.coloros16.liquidglass.engine.effect.RasterGallery
import com.coloros16.liquidglass.engine.effect.RasterMediaSlots
import com.coloros16.liquidglass.engine.effect.RasterRotationMotion
import com.coloros16.liquidglass.engine.effect.SpringLattice
import com.coloros16.liquidglass.engine.effect.TapRipple
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.engine.ElementPose
import com.coloros16.liquidglass.engine.FeatherPainter
import com.coloros16.liquidglass.engine.FullAodMotion
import com.coloros16.liquidglass.engine.MaskGeometry
import com.coloros16.liquidglass.engine.MaskLayerConfig
import com.coloros16.liquidglass.engine.LunarDate
import com.coloros16.liquidglass.engine.MaskShape
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneHandoff
import com.coloros16.liquidglass.engine.MoonLandingGate
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.MoonScenePhrase
import com.coloros16.liquidglass.engine.PhotoStyle
import com.coloros16.liquidglass.engine.PhotoStyleMotion
import com.coloros16.liquidglass.engine.PortraitSource
import com.coloros16.liquidglass.engine.CloudSpec
import com.coloros16.liquidglass.engine.DotSpec
import com.coloros16.liquidglass.engine.GradientStop
import com.coloros16.liquidglass.engine.LinearSpec
import com.coloros16.liquidglass.engine.RadialSpec
import com.coloros16.liquidglass.engine.RevealDimPolicy
import com.coloros16.liquidglass.engine.RidgePath
import com.coloros16.liquidglass.engine.SceneLayerConfig
import com.coloros16.liquidglass.engine.SceneSkyMath
import com.coloros16.liquidglass.engine.ContentWindow
import com.coloros16.liquidglass.engine.SceneSample
import com.coloros16.liquidglass.engine.HandPaintGeometry
import com.coloros16.liquidglass.engine.AodSketch
import com.coloros16.liquidglass.engine.GalaxyLight
import com.coloros16.liquidglass.engine.HandPaintSource
import com.coloros16.liquidglass.engine.HandPaintTimeline
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneTimeline
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.ScreenMetrics
import com.coloros16.liquidglass.engine.SeamProfilePolicy
import com.coloros16.liquidglass.engine.StageRenderSnapshot
import com.coloros16.liquidglass.engine.StageSnapshotEvaluator
import com.coloros16.liquidglass.engine.StyleCapabilities
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.WallpaperZoomSettle
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.WorldCenterPolicy
import com.coloros16.liquidglass.engine.TransitionEvaluator
import com.coloros16.liquidglass.engine.TransitionParams
import com.coloros16.liquidglass.engine.TransitionProfile
import com.coloros16.liquidglass.engine.WorldMaskPolicy
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.HomeTransitionOverride
import com.coloros16.liquidglass.engine.edit.AodSceneCapsule
import com.coloros16.liquidglass.engine.edit.ClockLayout
import com.coloros16.liquidglass.engine.edit.ClockText
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import com.coloros16.liquidglass.engine.edit.ElementOffsetTimeline
import com.coloros16.liquidglass.engine.effect.EffectAreaPolicy
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectParams
import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.engine.effect.EffectTextureCatalog
import com.coloros16.liquidglass.engine.effect.HomeMotion
import com.coloros16.liquidglass.engine.effect.IconEntranceState
import com.coloros16.liquidglass.engine.home.HomeGeometry
import com.coloros16.liquidglass.engine.home.HomeLayout
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.log.Lg
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Random
import kotlin.math.abs
import kotlin.math.min

/** 三态预览：息屏 / 锁屏 / 桌面，按引擎给的边与 t 求值，渲染同一份世界。 */
class AodPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var style: AodStyle = AodStyleCatalog.find(null)
        set(value) {
            field = value
            applyStyle(value)
            invalidate()
        }

    var useSystemWallpaper: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            subjectLayerKey = ""
            syncLensSource()
            warmEffectLayer()
            invalidate()
        }

    /** 壁纸效果 id：有原版贴图的走法线折射，模糊走糊底管线；选中即预处理。 */
    var lockWallpaperEffect: String = EffectCatalog.LOCK_WP_NONE
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            subjectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 特殊壁纸效果 id：景深走主体叠加层（要压在时钟之上，需掩码来源）；选中即预处理。 */
    var lockSpecialEffect: String = EffectCatalog.LOCK_SP_NONE
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            subjectLayerKey = ""
            syncRasterSensor()
            syncDepthSensor()
            warmEffectLayer()
            invalidate()
        }

    /** 桌面过渡 id：默认不接管走接缝配方，用户主动选淡出淡入才覆盖。 */
    var homeTransition: String = EffectCatalog.HOME_TRANSITION_NONE
        set(value) {
            if (field == value) return
            field = value
            applyHomeTransition()
            invalidate()
        }

    /** 桌面过渡时长：接管时替代样式真值，只作用锁屏↔桌面。 */
    var homeTransitionDurationMs: Float = 500f

    /** 壁纸效果强度 0–1：魅族玻璃折射幅度。 */
    var lockWallpaperIntensity: Float = 0.6f
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            subjectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 壁纸贴图糊底强度 0–1：0 = 普通档，>0 切原版 `.Blur` 参数组并按比例放大半径。 */
    var lockWallpaperBlur: Float = 0f
        set(value) {
            if (field == value) return
            field = value.coerceIn(0f, 1f)
            effectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 特殊效果强度 0–1：光栅、闪卡、液态等独立于壁纸强度。 */
    var lockSpecialIntensity: Float = 0.6f
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            subjectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 特殊效果作用范围：auto/full/subject/background/custom，与 hook 同一判定。 */
    var lockSpecialArea: String = EffectSettings.AREA_AUTO
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 液态折射档（原版 1..4）：进效果层键，换档重建。 */
    var liquidRefraction: Int = com.coloros16.liquidglass.engine.effect.LiquidEffectMath.DEFAULT_REFRACTION_GEAR
        set(value) {
            if (field == value) return
            field = value
            Lg.i(TAG, "liquid refraction gear=$value")
            effectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 自定义蒙版素材文本（prefs JSON：name+base64 PNG）；空=无。 */
    var effectMaskText: String? = null
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 闪卡 D5 图案素材文本（prefs JSON）；空=内置程序化软圆。 */
    var effectPatternText: String? = null
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            warmEffectLayer()
            invalidate()
        }

    /** 息屏液态效果减弱：液态特殊效果强度按 [GlassWeakPolicy.WEAK_SCALE] 打折。 */
    var aodGlassWeak: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            invalidate()
        }

    /** 锁屏液态效果减弱：同上，作用于锁屏面。 */
    var lockGlassWeak: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            effectLayerKey = ""
            invalidate()
        }

    /** 陀螺仪灵敏度倍率：1 = 原版，只作用于光栅角度映射。 */
    var lockSpecialGyroGain: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 2f)
            rasterMapper.gain = field
        }

    /** 相框模式：双照片相框（留光），相框照片叠在壁纸上。 */
    var framePair: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** 相框前景照片；null 时相框模式回退单照片。 */
    var framePhoto: Bitmap? = null
        set(value) {
            if (field === value) return
            field = value
            invalidate()
        }

    /** 照片类样式（星月/轻启/山脉/银河）的用户照片；null 时用默认壁纸/天空。 */
    var stylePhoto: Bitmap? = null
        set(value) {
            if (field === value) return
            field = value
            effectLayerKey = ""
            subjectLayerKey = ""
            syncLensSource()
            warmEffectLayer()
            invalidate()
        }

    /** 取景参数：中心 x/y（0–1）、大小（0.05–1）、角度（±45°）。 */
    var frameCropX: Float = 0.5f
    var frameCropY: Float = 0.5f
    var frameCropSize: Float = 1f
    var frameCropAngle: Float = 0f

    /** 息屏动态总闸：关=旋转/混色/倾斜全部冻结。 */
    var allowAodDynamic: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            syncMotionTick()
            invalidate()
        }

    /** 一直播放：跳过入场 3 秒旋转窗口，只影响旋转，不越过总闸。 */
    var aodAlwaysPlay: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            syncMotionTick()
            invalidate()
        }

    /** 启航混色幅度 0–100。 */
    var aodColorMix: Float = 60f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** 启航旋转速度（度/秒），0=停转。 */
    var aodRotateSpeed: Float = 12f

    /** 桌面图标入场效果 id 与三项参数；进桌面边按 index 错峰求值。 */
    var homeIconEffect: String = EffectCatalog.HOME_ICON_FOREGROUND_FLY
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var homeIconDurationMs: Float = 420f
    var homeIconTravelPercent: Float = 60f
        set(value) {
            if (field == value) return
            field = value
            syncMotionTick()
            invalidate()
        }

    /** 照片倾斜幅度（度），息屏期正弦摆动。 */
    var aodPhotoTilt: Float = 6f
        set(value) {
            if (field == value) return
            field = value
            syncMotionTick()
            invalidate()
        }

    /** 息屏附加信息行显示电量；关掉只保留编辑配置的附加信息。 */
    var aodInfoBattery: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** 场景化信息（流体云）开关：真机读 SystemUI 实时活动，预览只能用样例胶囊展示排版。 */
    var aodSceneInfo: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** 隐藏息屏时钟：只压时钟，内容与效果照常绘制；编辑态保留时钟以便拖拽。 */
    var aodClockHidden: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private var effectLayer: Bitmap? = null
    private var effectLayerKey: String = ""
    private var liquidMaskCache: SubjectMask? = null
    private var liquidMaskKey: String = ""
    private var effectLoading = false
    private var effectPending = false
    private var subjectLayer: Bitmap? = null
    private var subjectLayerKey: String = ""
    private var subjectWarnKey: String = ""
    private var subjectLoading = false
    private var subjectFailKey: String = ""
    private var subjectFailAt = 0L

    private val depthParallax = DepthParallaxMotion()
    private var depthSensorOn = false
    private var depthInvalidateAtMs = 0L
    private var depthLogAtMs = 0L
    private var depthDragging = false
    private var depthLastX = 0f
    private var depthLastY = 0f
    private var depthTickScheduled = false
    private var depthLastTickNanos = 0L

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rasterIntegrator = RasterRotationMotion.Integrator()
    private val rasterMapper = RasterRotationMotion.AngleMapper()
    private val rasterSpring = RasterAngleSpring()
    private var rasterSpringNanos = 0L
    private var rasterSpringScheduled = false
    private var rasterIndex = 0f
    @Volatile private var rasterGallerySize = 2
    private var rasterSensorOn = false
    private var rasterInvalidateAtMs = 0L
    private var rasterWindowVisible = false
    private var rasterMoving = false
    private val rasterMediaLock = Any()
    private var rasterMediaVersion = Int.MIN_VALUE
    private var rasterMediaImages: List<Bitmap?> = emptyList()

    private var springLattice: SpringLattice? = null
    private var springTapRipple: TapRipple? = null
    private var springNormalField: FloatArray? = null
    private var springNormalKey: String? = null
    private var springWidth = 0
    private var springHeight = 0
    private var springFrame = 0
    private var springScheduled = false
    private var springLastNanos = 0L
    private var springLogAtMs = 0L
    private var liquidWarpLayer: Bitmap? = null
    private var liquidWarpKey = ""
    private var liquidWarpBusy = false

    /** 触摸后逐帧推进弹簧格子；位移衰减到阈值即停，不做常驻轮询。 */
    private val springTick = Choreographer.FrameCallback { now ->
        springScheduled = false
        val lattice = springLattice ?: return@FrameCallback
        val dt = if (springLastNanos == 0L) {
            1f / 60f
        } else {
            ((now - springLastNanos) / 1_000_000_000.0).toFloat()
        }
        springLastNanos = now
        lattice.step(dt.coerceIn(0f, 1f / 30f))
        val ripple = springTapRipple
        ripple?.step(dt.coerceIn(0f, 1f / 30f))
        springFrame++
        invalidate()
        if (lattice.maxAbsDisplacement() > SPRING_EPS ||
            (ripple?.maxStrength() ?: 0f) > SPRING_TAP_EPS
        ) {
            scheduleSpring()
        } else {
            springLastNanos = 0L
            ripple?.reset()
            springFrame++
            Log.d(TAG, "spring-settle frames=$springFrame")
            invalidate()
        }
    }

    /** 弹簧补帧：只在动画期自调度，收敛即停并补一帧全画质。 */
    private val rasterTick = Choreographer.FrameCallback { now ->
        rasterSpringScheduled = false
        if (!rasterSensorOn) {
            rasterSpringNanos = 0L
            return@FrameCallback
        }
        val dt = if (rasterSpringNanos == 0L) {
            1f / 60f
        } else {
            ((now - rasterSpringNanos) / 1_000_000_000.0).toFloat()
        }
        rasterSpringNanos = now
        val angle = rasterSpring.step(dt)
        val running = rasterSpring.isRunning
        val due = now - rasterInvalidateAtMs >= 33_000_000L
        if (running && !due) {
            scheduleRasterTick()
            return@FrameCallback
        }
        rasterInvalidateAtMs = now
        val p = rasterMapper.progressOfFixed(angle, rasterGallerySize)
        if (p != rasterIndex || !running) {
            rasterIndex = p
            rasterMoving = running
            invalidate()
        }
        if (running) {
            scheduleRasterTick()
            return@FrameCallback
        }
        rasterSpringNanos = 0L
        val f = RasterGallery.frame(p, rasterGallerySize)
        Log.d(TAG, "raster-sensor idx=$p a=${f.a} b=${f.b} pa=${f.progressA} pm=${f.progressM} dir=${f.direction}")
    }

    private fun scheduleRasterTick() {
        if (rasterSpringScheduled) return
        rasterSpringScheduled = true
        Choreographer.getInstance().postFrameCallback(rasterTick)
    }

    private val rasterGyroListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!rasterIntegrator.onGyro(event.values, event.timestamp)) return
            val target = rasterMapper.fixedAngle(rasterIntegrator.pitchDegrees(), rasterGallerySize)
            rasterSpring.setRange(
                RasterRotationMotion.maxAngleFor(rasterGallerySize),
                RasterRotationMotion.maxAngleDurationFor(rasterGallerySize),
            )
            if (!rasterSpring.setTarget(target)) return
            scheduleRasterTick()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val depthGyroListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!depthParallax.onGyro(event.values, event.timestamp)) return
            val now = SystemClock.uptimeMillis()
            if (now - depthInvalidateAtMs < 33L) return
            depthInvalidateAtMs = now
            invalidate()
            if (now - depthLogAtMs >= 1_000L) {
                depthLogAtMs = now
                val pose = depthParallax.pose()
                Log.d(TAG, "depth-sensor dx=${pose.dx} dy=${pose.dy} s=${pose.scale}")
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** 拖动抬手后把视差拉回中心：弹簧动多久就续多少帧，落位即停。 */
    private val depthTick = Choreographer.FrameCallback { now ->
        depthTickScheduled = false
        val dt = if (depthLastTickNanos == 0L) {
            1f / 60f
        } else {
            ((now - depthLastTickNanos) / 1_000_000_000.0).toFloat()
        }
        depthLastTickNanos = now
        if (depthParallax.step(dt)) {
            invalidate()
            scheduleDepthTick()
        } else {
            depthLastTickNanos = 0L
        }
    }

    private var scene: SceneState = SceneState.AOD
    private var edge: TransitionEdge? = null
    private var t: Float = 0f
    private var sceneSpec: AodSceneSpec? = null
    private var styleId: String = Prefs.DEFAULT_ALIVE_AOD_STYLE_ID

    /** 元素布局编辑页的实时偏移覆盖：元素 id → 归一化偏移；null = 按已保存配置渲染。 */
    @Volatile private var elementOffsetsOverride: Map<String, ElementOffset>? = null

    /** 编辑页拖动期先走覆盖值，抬手落盘后再清空覆盖。 */
    fun setElementOffsetsOverride(offsets: Map<String, ElementOffset>?) {
        elementOffsetsOverride = offsets
        invalidate()
    }

    /** 元素布局编辑中：防烧屏漂移必须归零，否则手柄与选框跟不上元素。 */
    private fun driftFrozen(): Boolean = editDelegate.editing || elementOffsetsOverride != null

    /** 元素偏移（归一化）：读已保存配置或编辑期覆盖值，缺省 0。 */
    private fun offsetOf(elementId: String, surface: EditSurface): ElementOffset =
        elementOffsetsOverride?.get(elementId)
            ?: ElementOffsetStore.read(context, surface, styleId, elementId)

    private fun stateOffset(elementId: String, state: SceneState): ElementOffset = when (state) {
        SceneState.AOD -> offsetOf(elementId, EditSurface.AOD)
        SceneState.LOCK -> offsetOf(elementId, EditSurface.LOCK)
        SceneState.HOME -> ElementOffset.ZERO
    }

    /** 边内与静止同口径：端点逐值相等，避免落位帧横跳（与 hook 共用 [ElementOffsetTimeline]）。 */
    private fun elementOffsetAt(
        elementId: String,
        effEdge: TransitionEdge?,
        effT: Float,
    ): ElementOffset = ElementOffsetTimeline.along(effEdge, effT, scene) { state ->
        stateOffset(elementId, state)
    }

    /** 手机框在控件内的像素区域：元素归一化坐标一律以手机框为基准换算。 */
    fun phoneBounds(out: RectF) {
        out.set(phoneRect)
    }

    /**
     * 元素当前基值中心（手机框归一化，不含元素偏移），与绘制同源。
     *
     * 时钟取布局配置叠加锚点后的实际绘制中心；圆球取世界层圆心。选框据此对齐。
     */
    fun elementBaseCenter(state: SceneState, elementId: String): Pair<Float, Float>? {
        val spec = sceneSpec
        if (elementId == ElementLayout.LENS) {
            return spec?.let { WorldCenterPolicy.lensCenter(it.contentAnchor) }
        }
        // 笔迹与文字没有场景锚点：基位取注册表，与各自绘制口径同源（选框套得准元素）。
        if (elementId == ElementLayout.PAINT || elementId == ElementLayout.TEXT) {
            val e = ElementLayout.spec(EditSurface.AOD, styleId, elementId) ?: return null
            return e.defaultCx to e.defaultCy
        }
        // 照片网格基位跟内容锚点走（与 drawPhotoScene 的 uCenter 同源）。
        if (elementId == ElementLayout.PHOTO) {
            return spec?.let { WorldCenterPolicy.photoCenter(it.contentAnchor) }
        }
        if (elementId != ElementLayout.CLOCK) return null
        if (state == SceneState.AOD) portraitClockBase()?.let { return it }
        return editDelegate.clockBaseCenter(state)
            ?: spec?.clockAnchors?.get(state)?.let { it.centerX to it.centerY }
    }

    /** 人像款官方左上钟位（手机框归一化），与 drawSceneClock 的 portraitTopLeft 分支同源。 */
    private fun portraitClockBase(): Pair<Float, Float>? {
        val spec = sceneSpec ?: return null
        if (!spec.portrait) return null
        val w = phoneRect.width()
        val h = phoneRect.height()
        if (w <= 0f || h <= 0f) return null
        val entry = AodClockEntry.blend(clockEntryScale(), editDelegate.aodWeight(null, 0f))
        val scale = (spec.clockAnchors[SceneState.AOD]?.scale ?: 1f) * entry
        val measured = ClockGlyphPainter.measureTime(
            text, ClockLayout.fontPx(w, h, scale), timeText, deviceClock, -0.018f,
        )
        val center = PortraitSource.clockCenterPx(density * uiScale, measured[0], measured[1])
        return center[0] / w to center[1] / h
    }

    private var scrubP = -1f
    private var scrubT = 0f
    private var scrubEdge: TransitionEdge? = null
    private val clockMachine = ClockStateMachine(easing = Easing.STANDARD)
    private val sceneSample = SceneSample()

    /** 预览帧的唯一渲染输入：与真机幕布同一份字段定义，逐帧复用不新建。 */
    private val snapshot = StageRenderSnapshot()
    private val layers: SystemSceneMotion.Layers get() = snapshot.layers
    private val fullAodOut = FloatArray(2)

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val circle = Path()
    private val maskFramePath = Path()
    private val maskVeilPath = Path()
    private val rect = RectF()
    private val dst = RectF()
    private val src = Rect()
    private var wallpaper: Bitmap? = null
    private var homeWallpaper: Bitmap? = null
    private var wallpaperImages = AodWallpaperImages()
    private var sceneSky: Bitmap? = null
    private var sceneSkyLoading = false
    private var uiScale = 1f
    private val path = Path()

    private val lensRenderer = AodLensRenderer(context)
    private val lensPose = SailLensMotion.Pose()
    private val sailFade = SailLensMotion.Fade()
    private var lensAngleDeg = 0f
    private var lensTransitionAngle = 0f
    private var lensLastNanos = 0L
    private var lensScheduled = false
    private var lensSpinning = false
    private var aodLayerAlpha = 1f
    private var contentGate = 1f
    private val photoRenderer = PhotoSceneRenderer(context)
    private val photoMotion = PhotoStyleMotion.Values()
    /** 息屏球体渲染器按场景种类缓存：地球/火星/土星各有反照率贴图，月球另有法线。 */
    private val superPainter by lazy { SuperScenePainter(context) }
    private val moonRot = FloatArray(9)
    private val moonLight = FloatArray(3)
    private val previewFrame = MoonSceneHandoff.Sample()
    private val moonTrack = MoonSceneHandoff.Track()
    private val moonGate = MoonLandingGate()
    private var moonLock = 0
    private var moonHome = 0
    private var sceneKindCache: Scene3DKind? = null
    private var sceneKindReadAt = 0L
    private var moonReadStyle: String? = null
    private var moonLightDay: LocalDate? = null
    private var lightKind: Scene3DKind? = null
    private var moonSkipKey: String? = null
    private var moonLogKey: String? = null
    private var moonLogAt = 0L
    private var photoStyle: PhotoStyle? = null
    private var photoSequence: PhotoFrameSequence? = null
    private var handPaintRenderer: HandPaintRenderer? = null
    private var handPaintSide = -1
    private var handPaintSilks: List<com.coloros16.liquidglass.engine.HandPaintSilk>? = null
    private var handPaintRequested = -1
    private var handPaintLoading = false
    private val handPaintPlay = com.coloros16.liquidglass.engine.HandPaintTimeline.Play()
    private var handPaintDoneStyle = -1
    private var handPaintDoneOrigin = Long.MIN_VALUE
    private var lastHandPaintLogAt = 0L
    private var handPaintLayerLogAt = 0L
    private var handPaintLayerLogKey = ""
    private var photoFrame: Bitmap? = null
    private val phoneRect = RectF()
    private val phonePath = Path()
    private val editDelegate = AodPreviewEditDelegate(this)

    init {
        isClickable = true
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val aodMotion = com.coloros16.liquidglass.engine.effect.AodMotionState()

    private val lensTick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            lensScheduled = false
            if (!isAttachedToWindow) {
                lensSpinning = false
                return
            }
            val last = lensLastNanos
            lensLastNanos = frameTimeNanos
            if (last != 0L) {
                val speed = if (lensSpinActive()) {
                    (aodRotateSpeed / SailLensMotion.SPIN_DEG_PER_SEC).coerceIn(0f, 2f) *
                        spinWindowSpeed(SystemClock.uptimeMillis())
                } else {
                    0f
                }
                lensAngleDeg = SailLensMotion.spin(
                    lensAngleDeg,
                    (frameTimeNanos - last) / 1_000_000_000f,
                    speed,
                )
            }
            if (lensSpinning || motionAnimating() || lensSpinActive()) {
                invalidate()
                scheduleLensTick()
            }
        }
    }

    /**
     * 镜片壁纸自转帧泵是否推进：只在息屏静止态。
     *
     * 边内角度由 lensTransitionAngle 快照乘 alignment 驱动（展开归位、进息屏回到当前相位），
     * 帧泵若在边内推进，边末静止态首帧会跳相位。
     */
    private fun lensSpinActive(): Boolean {
        val activeEdge = if (scrubP >= 0f) scrubEdge else edge
        if (activeEdge != null) return false
        if (!AodSpinGate.active(allowAodDynamic, style.id == AodStyleCatalog.ID_SAIL, scene, activeEdge)) {
            return false
        }
        return spinWindowSpeed(SystemClock.uptimeMillis()) > 0f
    }

    /** 息屏动态帧泵按需武装：总闸开且（启航转/混色或照片摆）才逐帧，静止零回调。 */
    private fun syncMotionTick() {
        if (motionAnimating() || lensSpinActive()) scheduleLensTick() else if (!lensSpinning) stopLensTick()
    }

    private var aodEnterAtMs = 0L

    /** 记录进入息屏的时刻：入场边起算，离场边清零，静止息屏补记。 */
    private fun noteAodWindow(state: SceneState, edge: TransitionEdge?) {
        val now = SystemClock.uptimeMillis()
        if (edge != null) {
            when {
                edge.to == SceneState.AOD ->
                    if (aodEnterAtMs == 0L || !AodMotionWindow.running(now - aodEnterAtMs)) {
                        aodEnterAtMs = now
                    }
                edge.from == SceneState.AOD -> aodEnterAtMs = 0L
            }
            return
        }
        if (state == SceneState.AOD && aodEnterAtMs == 0L) aodEnterAtMs = now
    }

    /** 旋转窗口速度倍率：一直播放恒满速，其余按进入息屏后的时间线性递减。 */
    private fun spinWindowSpeed(nowMs: Long): Float {
        if (aodAlwaysPlay) return 1f
        if (aodEnterAtMs == 0L) return 1f
        return AodMotionWindow.speed(nowMs - aodEnterAtMs)
    }

    private val clockThin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val deviceClock: Typeface by lazy { ClockTypefaces.deviceThin(context) }
    private val clockLight = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val sans = Typeface.create("sans-serif", Typeface.NORMAL)
    private val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private var timeText = "12:28"
    private var dateText = "11月16日 周日"

    private val minuteTick = object : Runnable {
        override fun run() {
            refreshTime()
            invalidate()
            scheduleMinuteTick()
        }
    }

    private val maskProfile = TransitionProfile(
        scene = SceneLayerConfig(enabled = false),
        mask = MaskLayerConfig(enabled = true, easing = Easing.STANDARD),
        content = ContentLayerConfig(enabled = false, easing = Easing.STANDARD),
    )
    private val contentProfile = TransitionProfile(
        scene = SceneLayerConfig(enabled = false),
        mask = MaskLayerConfig(enabled = false, easing = Easing.STANDARD),
        content = ContentLayerConfig(enabled = true, easing = Easing.STANDARD),
    )
    /** 非 SCENE 样式的接缝配方：揭开两条边圆外不淡出（全景回息屏整屏直淡），其余四条边整屏纵向推移。 */
    private val seamProfiles: Map<TransitionEdge, TransitionProfile> = SEAM_EDGES.associateWith { e ->
        TransitionProfile(
            scene = SceneLayerConfig(enabled = false),
            mask = MaskLayerConfig(enabled = false, easing = Easing.STANDARD),
            content = ContentLayerConfig(enabled = false, easing = Easing.STANDARD),
        ).also { SeamProfilePolicy.apply(e, it) }
    }

    private val evaluator = TransitionEvaluator(
        profiles = hashMapOf(
            TransitionEdge.AOD_TO_LOCK to maskProfile,
            TransitionEdge.LOCK_TO_AOD to maskProfile,
            TransitionEdge.LOCK_TO_HOME to contentProfile,
            TransitionEdge.HOME_TO_LOCK to contentProfile,
            TransitionEdge.AOD_TO_HOME to contentProfile,
            TransitionEdge.HOME_TO_AOD to contentProfile,
        ),
        defaultProfile = contentProfile,
    )
    private val capabilities = StyleCapabilities(mask = true, crossfade = true)
    private val params: TransitionParams get() = snapshot.params
    private var screen = ScreenMetrics(1f, 1f, density)

    private val previewApps = HomeIconSource.all
    private val homePages = 2

    private var homeIcons: List<HomeIcon> = emptyList()
    private var iconsRequested = false
    private var homeGeometry: HomeGeometry? = null
    private var homeGeometryKey: String = ""
    private val iconBitmapCache = HashMap<Int, Pair<Drawable, Bitmap>>()
    private val labelMetrics = Paint.FontMetrics()

    private val sceneFields = SceneSkyMath.fields()
    private val stars = sceneFields.first
    private val moonMarks = sceneFields.second
    private val cloudBlobs = SceneSkyMath.cloudBlobs()
    private val backRidge = SceneSkyMath.backRidge()
    private val frontRidge = SceneSkyMath.frontRidge()

    private val starDots = ArrayList<DotSpec>()
    private val cloudSpecs = ArrayList<CloudSpec>()
    private val moonCraterSpecs = ArrayList<RadialSpec>()

    init {
        applyStyle(style)
        refreshTime()
    }

    private fun applyStyle(value: AodStyle) {
        clockTailEdge = null
        zoomSettleFrom = 0f
        scrubEdge = null
        styleId = value.id
        sceneSpec = AodSceneCatalog.forStyle(value.id)
        applyProfiles(value)
        syncPhotoStyle(value.id)
        syncHandPaintStyle(value.id)
        syncLensSource()
        lensSpinning = false
        syncMotionTick()
        val spec = sceneSpec ?: return
        for ((state, anchor) in spec.clockAnchors) {
            clockMachine.setAnchor(state, anchor, 0L, follow = false)
        }
        clockMachine.setAnchor(SceneState.HOME, homeClockAnchor(), 0L, follow = false)
        clockMachine.snapTo(scene, 0L)
    }

    /** 桌面时钟终点：真机锚点（桌面小部件>状态栏）优先，皆无走预览演示位（真机那一路是淡出）。 */
    private fun homeClockAnchor(): ClockAnchor =
        com.coloros16.liquidglass.hook.DesktopClockAnchorBridge.anchorOrNull()
            ?: ClockAnchorMapper.HOME_PREVIEW_DEMO

    private var sketchValue = ""
    private var sketchSilks: List<com.coloros16.liquidglass.engine.HandPaintSilk>? = null

    internal val greetingPainter = AodGreetingPainter()

    fun setSketch(value: String) {
        if (value == sketchValue) return
        sketchValue = value
        sketchSilks = AodSketch.decode(value).takeIf { it.isNotEmpty() }?.let(AodSketch::silks)
        handPaintPlay.reset()
        handPaintRenderer?.close()
        handPaintRenderer = null
        handPaintSide = -1
        handPaintRequested = -1
        if (style.id == AodStyleCatalog.ID_HANDPAINT) syncHandPaintStyle(style.id)
        invalidate()
    }

    private fun syncHandPaintStyle(styleId: String) {
        val style = AodSceneCatalog.handPaintOf(styleId)
        if (style <= 0) {
            handPaintRenderer?.close()
            handPaintRenderer = null
            handPaintSide = -1
            handPaintSilks = null
            handPaintRequested = -1
            handPaintPlay.reset()
            return
        }
        if (handPaintRequested == style) return
        handPaintRequested = style
        handPaintSilks = null
        handPaintPlay.reset()
        if (sketchSilks == null) requestHandPaint(style)
    }

    /** 轨迹后台单飞解析：设备原件不随包分发，就绪后重绘。 */
    private fun requestHandPaint(style: Int) {
        if (handPaintLoading) return
        handPaintLoading = true
        Thread({
            val silks = runCatching {
                com.coloros16.liquidglass.hook.DeviceHandPaint.obtain(style, context.cacheDir)
            }.getOrElse {
                Lg.w(TAG, "handpaint load failed style=$style ${it.javaClass.simpleName}")
                null
            }
            post {
                handPaintLoading = false
                if (handPaintRequested != style) return@post
                handPaintSilks = silks?.takeIf { it.isNotEmpty() } ?: AodSketch.sample
                if (silks == null) {
                    Lg.w(TAG, "handpaint unavailable style=$style 设备无轨迹")
                } else {
                    Lg.i(TAG, "handpaint ready style=$style silks=${silks.size} points=${silks.sumOf { it.points.size }}")
                }
                invalidate()
            }
        }, "aod-handpaint").apply { isDaemon = true }.start()
    }

    /** 照片类样式切换时重建帧序列与内容纹理；其它样式释放。 */
    private fun syncPhotoStyle(styleId: String) {
        val photo = AodSceneCatalog.photoOf(styleId)
        if (photo == null) {
            photoSequence?.close()
            photoSequence = null
            photoStyle = null
            photoFrame = null
            return
        }
        if (photoStyle?.id == photo.id && photoSequence != null) return
        photoSequence?.close()
        photoStyle = photo
        photoFrame = null
        val sequence = PhotoFrameSequence(context.assets, photo) {
            post { if (photoStyle?.id == photo.id) invalidate() }
        }
        sequence.prefetch(intArrayOf(photo.frames, 0, 1, 2, 3))
        photoSequence = sequence
    }

    private fun applyProfiles(value: AodStyle) {
        maskProfile.mask.centerXFraction = value.maskCenterX
        maskProfile.mask.centerYFraction = value.maskCenterY
        val scene = AodSceneCatalog.forStyle(value.id) != null
        val maskEdge = if (value.transition == AodTransition.MASK) maskProfile else contentProfile
        evaluator.setProfile(TransitionEdge.AOD_TO_LOCK, maskEdge)
        evaluator.setProfile(TransitionEdge.LOCK_TO_AOD, maskEdge)
        for (e in SEAM_EDGES) {
            val profile = if (scene) contentProfile else seamProfiles.getValue(e)
            evaluator.setProfile(e, profile)
        }
        applyHomeTransition()
        logSeam(value.id, scene)
    }

    /** 桌面过渡覆盖：走共用策略件，作用域与时长口径与 hook 侧同源。 */
    private fun applyHomeTransition() {
        val scene = AodSceneCatalog.forStyle(styleId) != null
        val settings = homeSettings()
        var overridden = false
        for (e in SEAM_EDGES) {
            if (!HomeTransitionOverride.governs(e)) continue
            val profile = HomeTransitionOverride.profileFor(e, settings)
            val base = if (scene) contentProfile else seamProfiles.getValue(e)
            evaluator.setProfile(e, profile ?: base)
            if (profile != null) overridden = true
        }
        logHomeTransition(scene, overridden, HomeTransitionOverride.durationMs(TransitionEdge.LOCK_TO_HOME, settings))
    }

    private fun homeSettings(): EffectSettings =
        EffectSettings().also {
            it.homeTransition = homeTransition
            it.setParam(EffectParams.HOME_TRANSITION_DURATION, homeTransitionDurationMs)
        }

    private var homeTransitionLogKey: String? = null

    private fun logHomeTransition(scene: Boolean, overridden: Boolean, durationMs: Long) {
        val key = "$styleId|$homeTransition|$scene|$homeTransitionDurationMs"
        if (key == homeTransitionLogKey) return
        homeTransitionLogKey = key
        Lg.i(
            TAG,
            "home-transition id=$homeTransition override=$overridden scene=$scene" +
                " durationMs=$durationMs edges=LOCK_TO_HOME,HOME_TO_LOCK",
        )
    }

    private var seamLogKey: String? = null

    private fun logSeam(styleId: String, scene: Boolean) {
        val key = "$styleId|$scene"
        if (key == seamLogKey) return
        seamLogKey = key
        Lg.i(TAG, "seam style=$styleId mode=${if (scene) "scene-crossfade" else "reveal(noOuterFade)+slide(0.22)"}")
    }

    /** 设置系统壁纸底图（接管壁纸时的背景）；单张入口按两侧同一张处理。 */
    fun setWallpaper(bitmap: Bitmap?) = setWallpapers(bitmap, bitmap)

    /** 锁屏侧与桌面侧各一张系统壁纸：息屏/锁屏用锁屏壁纸，桌面用桌面壁纸。 */
    fun setWallpapers(lock: Bitmap?, home: Bitmap?) = setWallpapers(lock, home, AodWallpaperImages())

    internal fun setWallpapers(lock: Bitmap?, home: Bitmap?, images: AodWallpaperImages) {
        wallpaperImages = images
        wallpaper = lock ?: home
        homeWallpaper = home ?: lock
        effectLayerKey = ""
        subjectLayerKey = ""
        syncLensSource()
        warmEffectLayer()
        invalidate()
    }

    /** 跟随壁纸来源（普通字符串键）：home / home_lock / lock。 */
    internal var wallpaperSourceOverride: String? = null

    private fun aodWallpaperSource(): String =
        wallpaperSourceOverride ?: Prefs.read(context).getString(Prefs.KEY_AOD_WALLPAPER_SOURCE, Prefs.DEFAULT_AOD_WALLPAPER_SOURCE)
            ?: Prefs.DEFAULT_AOD_WALLPAPER_SOURCE

    /** 只有「跟随壁纸」样式吃来源选择，其它样式仍按态取图。 */
    private fun followsWallpaperStyle(): Boolean = styleId == AodStyleCatalog.ID_WALLPAPER

    /**
     * 桌面当前是否为动态壁纸：只有动态壁纸才对应模块 3D 场景（月面）。
     *
     * 静态桌面壁纸时系统壁纸就是画面本体，不能叠月面；按秒缓存避免每帧走 binder。
     */
    private var liveWallpaperCheckedAt = 0L
    private var liveWallpaperValue = false

    private fun homeIsLiveWallpaper(): Boolean {
        if (wallpaperImages.home.isNotEmpty()) return false
        val now = SystemClock.uptimeMillis()
        if (now - liveWallpaperCheckedAt < 1000L) return liveWallpaperValue
        liveWallpaperCheckedAt = now
        liveWallpaperValue = try {
            WallpaperManager.getInstance(context).wallpaperInfo != null
        } catch (t: Throwable) {
            false
        }
        return liveWallpaperValue
    }

    /** 息屏是否画月面：跟随壁纸样式 + 来源=桌面 + 桌面是动态壁纸。 */
    private fun aodFollowsHomeWallpaper(): Boolean =
        followsWallpaperStyle() &&
            aodWallpaperSource() == Prefs.AOD_WALLPAPER_SOURCE_HOME &&
            homeIsLiveWallpaper()

    /** 桌面 3D 场景种类：息屏球体贴图按它选，TTL 内复用（与 hook 世界层同键同口径）。 */
    private fun scene3dKind(): Scene3DKind {
        val now = SystemClock.uptimeMillis()
        val cached = sceneKindCache
        if (cached != null && now - sceneKindReadAt < 500L) return cached
        val next = try {
            Scene3DKind.of(
                Prefs.read(context).getString(
                    Prefs.KEY_WALLPAPER_3D_SCENE, Prefs.DEFAULT_WALLPAPER_3D_SCENE,
                ),
            )
        } catch (t: Throwable) {
            Scene3DKind.CURVE
        }
        sceneKindCache = next
        sceneKindReadAt = now
        return next
    }

    /** 该态的底图：桌面取桌面壁纸，息屏/锁屏取锁屏壁纸，缺一侧回退另一侧。 */
    private fun wallpaperOf(state: SceneState): Bitmap? = when {
        state == SceneState.HOME -> homeWallpaper ?: wallpaper
        state == SceneState.AOD && followsWallpaperStyle() -> when (aodWallpaperSource()) {
            Prefs.AOD_WALLPAPER_SOURCE_LOCK,
            Prefs.AOD_WALLPAPER_SOURCE_HOME_LOCK -> wallpaper ?: homeWallpaper
            else -> homeWallpaper ?: wallpaper
        }
        else -> wallpaper ?: homeWallpaper
    }

    private fun effEdgeNow(): TransitionEdge? = if (scrubP >= 0f) scrubEdge else edge

    /** 世界层/效果层/亮度信号取哪张：桌面静止取桌面壁纸，边内取起点态壁纸。 */
    private fun backdropWallpaper(): Bitmap? {
        val e = effEdgeNow()
        return if (e == null && scene == SceneState.HOME) {
            wallpaperOf(SceneState.HOME)
        } else if (e != null) {
            wallpaperOf(e.from)
        } else {
            wallpaperOf(SceneState.LOCK)
        }
    }

    /** 底图优先级走共用策略件，与 hook 侧同口径；三者皆无时兜底用原壁纸。 */
    private fun backdropSource(hasSceneSky: Boolean = true): Bitmap? {
        val selected = if ((effEdgeNow()?.from ?: scene) == SceneState.HOME) wallpaperImages.home else wallpaperImages.lock
        if (AodWallpaperImages.custom(selected)) backdropWallpaper()?.let { return it }
        val wallpaperHere = if (useSystemWallpaper) backdropWallpaper() else null
        return when (
            com.coloros16.liquidglass.engine.BackdropSourcePolicy.backdropKind(
                stylePhoto != null, useSystemWallpaper, wallpaperHere != null, hasSceneSky && sceneSky != null,
            )
        ) {
            com.coloros16.liquidglass.engine.BackdropSourcePolicy.Kind.STYLE_PHOTO -> stylePhoto
            com.coloros16.liquidglass.engine.BackdropSourcePolicy.Kind.SYSTEM_WALLPAPER -> wallpaperHere
            com.coloros16.liquidglass.engine.BackdropSourcePolicy.Kind.SCENE_SKY -> sceneSky
            com.coloros16.liquidglass.engine.BackdropSourcePolicy.Kind.NONE -> null
        }
    }

    /** 底图来自哪一路：按位图身份判，不按能力位猜（能力位为真不等于这一路被选中）。 */
    private fun backdropTag(bmp: Bitmap?): String = when {
        bmp == null -> "none"
        bmp === stylePhoto -> "photo"
        bmp === sceneSky -> "sky"
        bmp === wallpaper || bmp === homeWallpaper -> "wall"
        else -> "other"
    }

    /**
     * 边内底图换源：源态壁纸已铺好，目标态壁纸按目标层的可见度叠上去。
     *
     * 只处理系统壁纸这一路；照片/场景天空底图不由系统壁纸接管，保持原样。
     */
    private fun drawTargetWallpaper(canvas: Canvas, w: Float, h: Float, zoom: Float, dx: Float, dy: Float, base: Bitmap?) {
        if (base !== wallpaper && base !== homeWallpaper) return
        val e = effEdgeNow() ?: return
        val target = wallpaperOf(e.to) ?: return
        if (target === base) return
        val a = destinationAlpha(e)
        if (a <= 0.002f) return
        drawBitmapCover(canvas, target, w, h, zoom, dx, dy, a)
    }

    /** 目标态内容层的可见度：底图交叉淡出跟同一层走，避免落位时底图跳一下。 */
    private fun destinationAlpha(e: TransitionEdge): Float = when (e.to) {
        SceneState.AOD -> layers.aodAlpha
        SceneState.LOCK -> layers.lockAlpha
        SceneState.HOME -> layers.homeAlpha
    }

    private var backdropLogKey: String? = null

    private var brightBackdropKey = 0
    private var brightBackdropValue = false
    private var brightLogKey = ""

    /** 底图平均亮度决定标签与 Dock 的明暗配色；取不到像素时保持暗壁纸配色。 */
    private fun isBrightBackdrop(): Boolean {
        val bmp = backdropSource() ?: return false
        val key = System.identityHashCode(bmp) * 31 + backdropTag(bmp).hashCode()
        if (key == brightBackdropKey) return brightBackdropValue
        val avg = averageLuminance(bmp) ?: return false
        brightBackdropKey = key
        brightBackdropValue = HomeLayout.isBrightWallpaper(avg)
        val logKey = "${backdropTag(bmp)}|$avg|$brightBackdropValue"
        if (logKey != brightLogKey) {
            brightLogKey = logKey
            Lg.i(TAG, "home-bright tag=${backdropTag(bmp)} avg=$avg bright=$brightBackdropValue")
        }
        return brightBackdropValue
    }

    /** 隔点采样求整图平均亮度；硬件位图无法逐像素读取时返回 null。 */
    private fun averageLuminance(bmp: Bitmap): Int? {
        if (bmp.isRecycled || bmp.config == Bitmap.Config.HARDWARE) return null
        var sum = 0L
        var n = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                sum += BrightnessGrid.luminance(bmp.getPixel(x, y))
                n++
                x += BRIGHT_SAMPLE_STEP
            }
            y += BRIGHT_SAMPLE_STEP
        }
        return if (n == 0) null else (sum / n).toInt()
    }
    private var backdropLogAt = 0L

    /** 底图裁决诊断：按结论判重，换款/换态/换底图各打一条。 */
    private fun logBackdrop(where: String, bmp: Bitmap?) {
        val tag = backdropTag(bmp)
        val side = when {
            bmp == null || tag != "wall" -> "-"
            bmp === wallpaper && bmp === homeWallpaper -> "both"
            bmp === wallpaper -> "lock"
            else -> "home"
        }
        val size = if (bmp == null) "-" else "${bmp.width}x${bmp.height}"
        val key = "$where|$styleId|$scene|$tag|$size|$useSystemWallpaper|$side"
        val now = SystemClock.uptimeMillis()
        if (key == backdropLogKey && now - backdropLogAt < 800L) return
        backdropLogKey = key
        backdropLogAt = now
        Lg.i(
            TAG,
            "preview-backdrop at=$where style=$styleId state=$scene from=$tag " +
                "src=$size sys=$useSystemWallpaper side=$side",
        )
    }

    private fun lensSource(): Bitmap? = backdropSource() ?: wallpaper

    private fun syncLensSource() {
        lensRenderer.setSource(lensSource(), PREVIEW_ASPECT)
        val photo = photoStyle ?: return
        if (photo.id == 5 && lensSource() == null) {
            photoRenderer.setSource(PhotoSceneRenderer.emptyGalaxySource, PREVIEW_ASPECT, photo.blur)
        } else {
            photoRenderer.setSource(lensSource(), PREVIEW_ASPECT, photo.blur)
        }
    }

    /** 内联编辑委托：布局配置与回调由预览控制器接线。 */
    val edit: AodPreviewEditDelegate get() = editDelegate

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editDelegate.onTouchEvent(event)) return true
        if (handleSpringTouch(event)) return true
        if (handleDepthTouch(event)) return true
        return super.onTouchEvent(event)
    }

    /** 景深预览：单指拖动直接推视差，抬手回中；边内与其它场景不接管。 */
    private fun handleDepthTouch(event: MotionEvent): Boolean {
        if (lockSpecialEffect != EffectCatalog.LOCK_SP_DEPTH_3D) return false
        if (scene != SceneState.LOCK || edge != null) return false
        val pw = phoneRect.width()
        val ph = phoneRect.height()
        if (pw < 4f || ph < 4f) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                depthDragging = true
                depthLastX = event.x
                depthLastY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!depthDragging) return false
                val dx = (event.x - depthLastX) / (pw * 0.35f)
                val dy = (event.y - depthLastY) / (ph * 0.35f)
                depthLastX = event.x
                depthLastY = event.y
                depthParallax.dragBy(dx, dy)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!depthDragging) return false
                depthDragging = false
                depthParallax.endDrag()
                scheduleDepthTick()
                invalidate()
                return true
            }
        }
        return false
    }

    /** 息屏玻璃开关：与 hook 同读一个键，预览侧按 500ms 惰性复查。 */
    private fun aodGlassOn(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (glassPrefAt != 0L && now - glassPrefAt < 500L) return glassPrefOn
        glassPrefAt = now
        glassPrefOn = runCatching {
            Prefs.read(context).getBoolean(Prefs.KEY_ALIVE_AOD_GLASS, Prefs.DEFAULT_ALIVE_AOD_GLASS)
        }.getOrDefault(glassPrefOn)
        return glassPrefOn
    }

    private var glassPrefAt = 0L
    private var glassPrefOn = false

    /** 刷新当前态 / 边 + 进度。 */
    fun render(scene: SceneState, edge: TransitionEdge?, t: Float) {
        // 拖动期 this.edge 恒 null，落位取边要认拖动走过的那一段
        val fromScrub = this.edge == null && scrubEdge != null
        val prevEdge = this.edge ?: scrubEdge
        val prevT = if (fromScrub) scrubT else this.t
        this.scene = scene
        this.edge = edge
        this.t = t.coerceIn(0f, 1f)
        noteAodWindow(scene, edge)
        this.scrubP = -1f
        scrubEdge = null
        editDelegate.state = scene
        // 三态预览的自绘钟都取同一份玻璃底图，与真机 hook 口径一致
        editDelegate.glassBackdrop =
            if (aodGlassOn()) backdropSource() else null
        if (edge != null && edge != prevEdge) {
            lensTransitionAngle = lensAngleDeg
            lensAngleDeg = when (edge) {
                TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK -> lensPose.angleDeg
                else -> lensAngleDeg
            }
        } else if (edge == null && scene != SceneState.AOD) {
            lensAngleDeg = 0f
        }
        if (edge != null) {
            editDelegate.cancelTouch()
            clockTailEdge = null
            zoomSettleFrom = 0f
            // 刚进边：入边起点与上一静止态不同时补一段（HOME_TO_LOCK 起始 1.0→1.1 同族）
            if (prevEdge == null) {
                startEnterZoom(edge)
            }
        } else if (prevEdge != null) {
            startZoomSettle(prevEdge, prevT, scene)
        }
        if (edge == null && prevEdge != null && !fromScrub &&
            AodClockEntry.entering(prevEdge) && scene == SceneState.AOD
        ) {
            val edgeMs = edgeMsFor(prevEdge)
            if (AodClockEntry.tailMs(edgeMs) > 0L) {
                clockTailEdge = prevEdge
                clockTailEdgeMs = edgeMs
                clockTailStartMs = SystemClock.uptimeMillis()
                scheduleClockTail()
            }
        }
        if (sceneSpec != null) {
            if (edge == null) {
                clockMachine.snapTo(scene, 0L)
            } else {
                clockMachine.onTransition(edge, this.t, SystemSceneMotion.clockCurve(edge))
            }
        }
        invalidate()
    }

    /** 拖动起始：先把起点记下，后续按手指移动方向选有向边。 */
    fun beginScrub(p: Float) {
        lensTransitionAngle = lensAngleDeg
        scrubP = p.coerceIn(0f, 1f)
        scrubT = SceneTimeline.localT(scrubP)
        scrubEdge = null
    }

    /** 整轨拖动：p=0 息屏 / 0.5 锁屏 / 1 桌面，画面与手指 1:1，不走缓动。 */
    fun renderScrub(p: Float) {
        val q = p.coerceIn(0f, 1f)
        val prev = scrubP
        val retained = scrubEdge?.takeIf { edge ->
            val from = SceneTimeline.anchor(edge.from)
            val to = SceneTimeline.anchor(edge.to)
            val low = minOf(from, to)
            val high = maxOf(from, to)
            prev > low && prev < high && q in low..high
        }
        val nextEdge = retained ?: SceneTimeline.scrubEdgeAt(q, prev >= 0f && q < prev)
        val from = SceneTimeline.anchor(nextEdge.from)
        val to = SceneTimeline.anchor(nextEdge.to)
        scrubP = q
        scrubT = ((q - from) / (to - from)).coerceIn(0f, 1f)
        scrubEdge = nextEdge
        clockTailEdge = null
        zoomSettleFrom = 0f
        if (sceneSpec != null) clockMachine.onTimeline(scrubP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.BLACK
        canvas.drawRect(0f, 0f, w, h, fill)

        val sideInset = 16f * density
        val topInset = 96f * density
        val bottomInset = 212f * density
        val availW = (w - sideInset * 2f).coerceAtLeast(1f)
        val availH = (h - topInset - bottomInset).coerceAtLeast(1f)
        var pw = availH * PREVIEW_ASPECT
        var ph = availH
        if (pw > availW) {
            pw = availW
            ph = pw / PREVIEW_ASPECT
        }
        if (pw < 2f || ph < 2f) return
        val px = (w - pw) / 2f
        val py = topInset + (availH - ph) / 2f
        phoneRect.set(px, py, px + pw, py + ph)
        val corner = 18f * density

        fill.shader = RadialGradient(
            w / 2f, py + ph * 0.5f, maxOf(pw, ph) * 0.68f,
            intArrayOf(0x1E2A3A4E, 0x00000000),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        phonePath.reset()
        phonePath.addRoundRect(phoneRect, corner, corner, Path.Direction.CW)
        val clip = canvas.save()
        canvas.clipPath(phonePath)
        canvas.translate(px, py)
        screen = ScreenMetrics(pw, ph, density)
        uiScale = min(pw / (360f * density), ph / (800f * density)).coerceAtLeast(0.1f)

        lensSpinning = false
        val spec = sceneSpec
        if (spec != null) {
            drawSceneWorld(canvas, pw, ph, spec)
            val aodContent = layers.aodAlpha * if (spec.lens) {
                SailLensMotion.aodWidgetVisibility(effEdgeNow(), if (scrubP >= 0f) scrubT else t, 1f)
            } else {
                1f
            }
            if (aodContent > 0.002f) {
                val aodLayer = canvas.saveLayerAlpha(0f, 0f, pw, ph, (aodContent * 255f).toInt())
                editDelegate.drawContent(canvas, pw, ph, SceneState.AOD)
                canvas.restoreToCount(aodLayer)
            }
        } else {
            val rawEdge = if (scrubP >= 0f) scrubEdge else edge
            val rawT = if (scrubP >= 0f) scrubT else t
            val e = rawEdge
            if (e == null) {
                drawWallpaperOnce(canvas, pw, ph, sceneDim(scene))
                drawState(canvas, scene, pw, ph, 1f)
                if (sceneSpec != null) drawSceneClock(canvas, pw, ph)
            } else {
                evaluator.evaluate(e, rawT, screen, capabilities, capabilities, params, null, scrubP >= 0f)
                SeamProfilePolicy.opaqueSlide(evaluator.profileOf(e).content, params)
                if (SeamProfilePolicy.fullFadeEdge(style.form == AodForm.FULL, e)) {
                    params.maskEnabled = false
                    params.srcAlpha = 1f
                    params.dstAlpha = 1f
                }
                SystemSceneMotion.sample(
                    e, rawT, layers, direct = scrubP >= 0f,
                    edgeMs = edgeMsFor(e),
                )
                applyFullAodAlpha()
                logPreviewFrame(params.maskEnabled)
                val veilOwnsDim = WorldMaskPolicy.veilDrawable(
                    worldDrawn = false,
                    maskEnabled = params.maskEnabled,
                    radiusDrawable = MaskGeometry.drawable(params.maskRadius),
                    maskByFrame = params.maskByFrame,
                )
                val revealSplit = veilOwnsDim && RevealDimPolicy.applies(e)
                val srcDim = SystemSceneMotion.dimOf(e.from)
                val dstDim = SystemSceneMotion.dimOf(e.to)
                val baseDim = if (revealSplit) RevealDimPolicy.base(srcDim, dstDim) else 0f
                drawWallpaperOnce(
                    canvas, pw, ph,
                    when {
                        revealSplit -> baseDim
                        veilOwnsDim -> 0f
                        else -> layers.dim
                    },
                )
                val aodBaseOnScreen = SeamProfilePolicy.baseHandoverEdge(e)

                if (params.srcAlpha > 0.002f) {
                    val layer = canvas.saveLayerAlpha(0f, 0f, pw, ph, (params.srcAlpha * 255f).toInt())
                    drawStateTransformed(
                        canvas, e.from, pw, ph, stateAlpha(e.from, e, true),
                        params.srcDx, params.srcDy, params.srcScale, aodBaseOnScreen,
                    )
                    canvas.restoreToCount(layer)
                }

                if (params.maskEnabled && MaskGeometry.drawable(params.maskRadius)) {
                    circle.reset()
                    when (params.maskShape) {
                        MaskShape.CIRCLE -> circle.addCircle(
                            params.maskCenterX, params.maskCenterY, params.maskRadius, Path.Direction.CW,
                        )
                        MaskShape.ROUNDED_RECT -> {
                            val half = MaskGeometry.roundedRectHalfExtents(params.maskRadius, pw, ph)
                            val corner = MaskGeometry.roundedRectCornerPx(params.maskRadius, min(pw, ph))
                            rect.set(
                                params.maskCenterX - half[0], params.maskCenterY - half[1],
                                params.maskCenterX + half[0], params.maskCenterY + half[1],
                            )
                            circle.addRoundRect(rect, corner, corner, Path.Direction.CW)
                        }
                    }
                    val target = canvas.save()
                    canvas.clipPath(circle)
                    drawStateTransformed(
                        canvas, e.to, pw, ph, stateAlpha(e.to, e, false),
                        params.dstDx, params.dstDy, params.dstScale, aodBaseOnScreen,
                    )
                    canvas.restoreToCount(target)
                    drawMaskFeather(
                        canvas, pw, ph, params,
                        alpha = if (revealSplit) RevealDimPolicy.extra(srcDim, dstDim) else layers.dim,
                        inside = revealSplit && RevealDimPolicy.extraInside(srcDim, dstDim),
                        base = if (revealSplit) baseDim else layers.dim,
                    )
                } else if (rawT >= 0.9999f) {
                    drawStateTransformed(
                        canvas, e.to, pw, ph, stateAlpha(e.to, e, false),
                        0f, 0f, 1f, aodBaseOnScreen,
                    )
                } else if (params.dstAlpha > 0.002f) {
                    val layer = canvas.saveLayerAlpha(0f, 0f, pw, ph, (params.dstAlpha * 255f).toInt())
                    drawStateTransformed(
                        canvas, e.to, pw, ph, stateAlpha(e.to, e, false),
                        params.dstDx, params.dstDy, params.dstScale, aodBaseOnScreen,
                    )
                    canvas.restoreToCount(layer)
                }
                if (sceneSpec != null) drawSceneClock(canvas, pw, ph)
            }
        }
        if (sceneSpec == null && edge == null && scrubP < 0f && scene == SceneState.LOCK) {
            val special = lockSpecialEffect
            val depth = special == EffectCatalog.LOCK_SP_DEPTH_3D
            if (special == EffectCatalog.LOCK_SP_BOKEH || depth) {
                requestSubjectLayer(pw, ph)?.let { layer ->
                    if (depth) {
                        BackdropFit.coverRect(pw, ph, layer.width, layer.height, wallpaperZoom())?.let { box ->
                            iconPaint.alpha = 255
                            DepthParallaxRenderer.draw(
                                canvas, layer, box, depthParallax.pose(), pw, ph, iconPaint,
                            )
                        }
                    } else {
                        drawBitmapCover(canvas, layer, pw, ph, wallpaperZoom(), 0f, 0f)
                    }
                }
            }
        }
        editDelegate.phoneRect.set(phoneRect)
        editDelegate.drawEditing(canvas, pw, ph)
        canvas.restoreToCount(clip)

        framePaint.strokeWidth = density
        framePaint.shader = null
        framePaint.color = 0x2EFFFFFF
        canvas.drawRoundRect(phoneRect, corner, corner, framePaint)

        if (lensSpinning || motionAnimating() || lensSpinActive()) scheduleLensTick() else stopLensTick()
    }

    /** 息屏动态是否需要在场逐帧：总闸开 + 息屏在场 + 该样式有动参数。 */
    private fun motionAnimating(): Boolean {
        if (!allowAodDynamic) return false
        val aodVisible = scene == SceneState.AOD ||
            (edge != null && (edge!!.from == SceneState.AOD || edge!!.to == SceneState.AOD))
        if (!aodVisible) return false
        val photo = sceneSpec?.photo
        return AodSpinGate.stillAnimating(
            allowAodDynamic,
            style.id == AodStyleCatalog.ID_SAIL,
            aodRotateSpeed,
            aodColorMix,
            aodPhotoTilt,
            tiltEnabled = photo != null && PhotoStyleMotion.tiltEnabled(photo.id),
            spinWindowRunning = spinWindowSpeed(SystemClock.uptimeMillis()) > 0f,
        )
    }

    private fun scheduleLensTick() {
        if (lensScheduled) return
        lensScheduled = true
        Choreographer.getInstance().postFrameCallback(lensTick)
    }

    private fun stopLensTick() {
        if (lensScheduled) {
            Choreographer.getInstance().removeFrameCallback(lensTick)
            lensScheduled = false
        }
        lensLastNanos = 0L
    }

    /** 壁纸与压暗整屏只画一次：各态只画自己的内容，避免同屏双画与压暗跳变。 */
    private fun drawWallpaperOnce(canvas: Canvas, w: Float, h: Float, dim: Float) {
        if (!drawWallpaperBackground(canvas, w, h, 0f)) {
            drawAmbientWallpaper(canvas, w, h)
        }
        val a = (dim.coerceIn(0f, 1f) * 255f).toInt()
        if (a <= 0) return
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.argb(a, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, fill)
    }

    private fun sceneDim(state: SceneState): Float = when (state) {
        SceneState.AOD -> SystemSceneMotion.DIM_AOD
        SceneState.LOCK -> SystemSceneMotion.DIM_LOCK
        SceneState.HOME -> SystemSceneMotion.DIM_HOME
    }

    /**
     * 遮罩边缘羽化：分派与 hook 同源，圆走径向渐变、圆角矩形走路径环带。
     *
     * [alpha] 是羽化带上的额外压暗，[inside] 决定它落在形状内还是形状外。
     * 揭开边按策略分内外（区内取目标态、区外取源态），其余边一律落区外。
     */
    private fun drawMaskFeather(
        canvas: Canvas,
        w: Float,
        h: Float,
        p: TransitionParams,
        alpha: Float,
        inside: Boolean,
        base: Float,
    ) {
        val outer = MaskGeometry.featherOuterPx(p.maskRadius, p.maskFeather)
        if (outer <= 0f) return
        val veil = Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), 0, 0, 0)
        fill.style = Paint.Style.FILL
        when (FeatherPainter.mode(p.maskShape, p.maskRadius, p.maskFeather)) {
            FeatherPainter.Mode.RADIAL -> {
                val stop = FeatherPainter.radialStop(p.maskRadius, p.maskFeather)
                fill.shader = RadialGradient(
                    p.maskCenterX, p.maskCenterY, outer,
                    if (inside) {
                        intArrayOf(veil, veil, 0x00000000)
                    } else {
                        intArrayOf(0x00000000, 0x00000000, veil)
                    },
                    floatArrayOf(0f, stop, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, fill)
                fill.shader = null
                logFeather(if (inside) "radial-in" else "radial", p, outer, veil, base, alpha)
                return
            }

            FeatherPainter.Mode.PATH_RING -> {
                if (inside) {
                    drawFeatherRingInside(canvas, w, h, p, veil)
                } else {
                    drawFeatherRing(canvas, w, h, p, veil)
                }
                logFeather(if (inside) "ring-in" else "ring", p, outer, veil, base, alpha)
                return
            }

            FeatherPainter.Mode.NONE -> Unit
        }
        addMaskShape(maskVeilPath, p.maskShape, p.maskCenterX, p.maskCenterY, outer, w, h)
        fill.shader = null
        fill.color = veil
        if (!inside) maskVeilPath.op(fullRectPath(w, h), maskVeilPath, Path.Op.DIFFERENCE)
        canvas.drawPath(maskVeilPath, fill)
        logFeather(if (inside) "hard-in" else "hard", p, outer, veil, base, alpha)
    }

    /** 非圆形羽化：由外向内逐层画轮廓差集，每层不透明度按 src-over 反解值。 */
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
            addMaskShape(maskVeilPath, p.maskShape, p.maskCenterX, p.maskCenterY, r, w, h)
            maskVeilPath.op(fullRectPath(w, h), maskVeilPath, Path.Op.DIFFERENCE)
            fill.color = Color.argb(a, 0, 0, 0)
            canvas.drawPath(maskVeilPath, fill)
        }
    }

    /** 非圆形内侧羽化：由外向内逐层画整块轮廓，中心满值、外沿归零。 */
    private fun drawFeatherRingInside(canvas: Canvas, w: Float, h: Float, p: TransitionParams, veil: Int) {
        val inner = MaskGeometry.featherInnerPx(p.maskRadius, p.maskFeather)
        val outer = MaskGeometry.featherOuterPx(p.maskRadius, p.maskFeather)
        val steps = FeatherPainter.RING_STEPS
        val baseAlpha = Color.alpha(veil)
        fill.shader = null
        for (i in steps - 1 downTo 0) {
            val step = FeatherPainter.ringStepInside(i, steps)
            val r = inner + (outer - inner) * step[0]
            val a = (baseAlpha * step[1]).toInt().coerceIn(0, 255)
            if (a <= 0) continue
            addMaskShape(maskVeilPath, p.maskShape, p.maskCenterX, p.maskCenterY, r, w, h)
            fill.color = Color.argb(a, 0, 0, 0)
            canvas.drawPath(maskVeilPath, fill)
        }
    }

    /** 整屏矩形路径，供差集用；与形状路径共用同一 Path 实例前先取差。 */
    private fun fullRectPath(w: Float, h: Float): Path {
        maskFramePath.reset()
        maskFramePath.addRect(0f, 0f, w, h, Path.Direction.CW)
        return maskFramePath
    }

    /** 按形状构造轮廓；半径语义与揭开裁切分支一致。 */
    private fun addMaskShape(
        target: Path,
        shape: MaskShape,
        cx: Float,
        cy: Float,
        r: Float,
        w: Float,
        h: Float,
    ) {
        target.reset()
        when (shape) {
            MaskShape.CIRCLE -> target.addCircle(cx, cy, r, Path.Direction.CW)
            MaskShape.ROUNDED_RECT -> {
                val half = MaskGeometry.roundedRectHalfExtents(r, w, h)
                val corner = MaskGeometry.roundedRectCornerPx(r, min(w, h))
                rect.set(cx - half[0], cy - half[1], cx + half[0], cy + half[1])
                target.addRoundRect(rect, corner, corner, Path.Direction.CW)
            }
        }
    }

    private var featherLogKey: String? = null
    private var featherLogAt = 0L

    /** 羽化诊断：画法/形状/外径/基线与额外压暗同条，能核对两侧是否同口径。 */
    private fun logFeather(
        mode: String,
        p: TransitionParams,
        outer: Float,
        veil: Int,
        base: Float,
        extra: Float,
    ) {
        val now = SystemClock.uptimeMillis()
        val key = "$mode|${p.maskShape}|${(outer / 20f).toInt()}|${Color.alpha(veil)}"
        if (key == featherLogKey && now - featherLogAt < 800L) return
        featherLogKey = key
        featherLogAt = now
        Lg.i(
            TAG,
            "mask-feather mode=$mode shape=${p.maskShape} r=${"%.1f".format(p.maskRadius)} " +
                "f=${"%.1f".format(p.maskFeather)} outer=${"%.1f".format(outer)} " +
                "dim=${"%.3f".format(base)} extra=${"%.3f".format(extra)} a=${Color.alpha(veil)}",
        )
    }

    private fun drawState(
        canvas: Canvas,
        state: SceneState,
        w: Float,
        h: Float,
        alpha: Float,
        aodBaseOnScreen: Boolean = false,
    ) {
        when (state) {
            SceneState.AOD -> drawAod(canvas, w, h, alpha, aodBaseOnScreen)
            SceneState.LOCK -> drawLock(canvas, w, h, alpha)
            SceneState.HOME -> drawHome(canvas, w, h, alpha)
        }
    }

    /**
     * 画一层转场状态：底色交接边把息屏底色留在屏幕坐标，前景内容照常位移缩放。
     *
     * 底色是整屏背景，跟着内容一起移出屏的话要等整层撤掉才消失，
     * 壁纸在落位前只能露出一条边。
     */
    private fun drawStateTransformed(
        canvas: Canvas,
        state: SceneState,
        w: Float,
        h: Float,
        alpha: Float,
        dx: Float,
        dy: Float,
        scale: Float,
        aodBaseOnScreen: Boolean,
    ) {
        val baseOnScreen = aodBaseOnScreen && state == SceneState.AOD && style.paintsOpaqueBase
        if (baseOnScreen) drawAodBase(canvas, w, h, alpha)
        if (state != SceneState.HOME) {
            canvas.translate(dx, dy)
            canvas.scale(scale, scale, w / 2f, h / 2f)
        }
        drawState(canvas, state, w, h, alpha, baseOnScreen)
    }

    /** 息屏整屏底色：不跟前景位移，按传入可见度淡入淡出。 */
    private fun drawAodBase(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        if (a <= 0) return
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.argb(a, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, fill)
    }

    /**
     * 转场中某态的自身可见度。
     *
     * 息屏层只在「全景形态」或「揭开边离场」时淡出；全景回息屏时锁屏层同步反向淡出，
     * 其余一律不透明（规则在引擎件里）。
     */
    private fun stateAlpha(state: SceneState, edge: TransitionEdge, leaving: Boolean): Float {
        val full = style.form == AodForm.FULL
        if (state == SceneState.LOCK) {
            if (edge.from == SceneState.HOME || edge.to == SceneState.HOME) return 1f - layers.homeAlpha
            return SeamProfilePolicy.lockSelfAlpha(full, edge, leaving, layers.aodAlpha)
        }
        if (state == SceneState.HOME) {
            return 1f
        }
        if (state != SceneState.AOD) return 1f
        return SeamProfilePolicy.aodSelfAlpha(full, edge, leaving, layers.aodAlpha)
    }

    // ---------------------------------------------------------------- 息屏态

    private fun drawAod(
        canvas: Canvas,
        w: Float,
        h: Float,
        alpha: Float,
        aodBaseOnScreen: Boolean = false,
    ) {
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255f).toInt())
        } else {
            -1
        }
        val full = style.form == AodForm.FULL
        if (style.paintsOpaqueBase) {
            if (!aodBaseOnScreen) {
                fill.style = Paint.Style.FILL
                fill.shader = null
                fill.color = Color.BLACK
                canvas.drawRect(0f, 0f, w, h, fill)
            }
            drawAodFrame(canvas, w, h)
        }

        if (style.id == AodStyleCatalog.ID_PORTRAIT) {
            radial(canvas, w / 2f, h * 0.96f, w * 0.30f, alphaColor(style.accent, 0.16f), 0x00000000)
        }

        if (style.id == AodStyleCatalog.ID_TEXT) {
            text.typeface = clockLight
            text.textSize = sp(17f)
            text.letterSpacing = 0.22f
            text.textAlign = Paint.Align.CENTER
            text.color = alphaColor(style.accent, 0.78f)
            // 防烧屏：问候语与挂机钟同一漂移权重，编辑/拖拽期冻结。
            val greetingDrift = if (driftFrozen()) 0f else {
                AodDrift.offsetY(SystemClock.uptimeMillis()) * AodClockEntry.weightOf(
                    effEdgeNow(), if (scrubP >= 0f) scrubT else t, scene,
                )
            }
            // 局部编辑器写入的「文字」偏移：与滚轮同口径只平移基位。
            val greetingOff = stateOffset(ElementLayout.TEXT, SceneState.AOD)
            val greetingY = h * 0.5f - (if (full) h * 0.20f else h * 0.16f) +
                greetingDrift * h + greetingOff.dy * h
            greetingPainter.draw(canvas, text, w, w / 2f + greetingOff.dx * w, greetingY)
        }

        val base = if (full) h * 0.198f else h * 0.142f
        // 无布局注入时的缺省位与 hook 同源（编辑基线），不再本地写 0.50/0.52，横轴也不写 w/2f
        val aodBase = com.coloros16.liquidglass.engine.ClockAnchorCompose.baseOf(EditSurface.AOD)
        val centerX = w * aodBase.centerX
        val centerY = h * aodBase.centerY
        val timeColor = when (style.id) {
            AodStyleCatalog.ID_STARMOON -> 0xFFC9D8EC.toInt()
            AodStyleCatalog.ID_TEXT -> 0xFFCBE3D7.toInt()
            AodStyleCatalog.ID_PORTRAIT -> 0xFFD8CCEA.toInt()
            else -> if (full) 0xFFD3DCE8.toInt() else 0xFFB7BDC4.toInt()
        }
        val factor = aodClockFactor(1f)
        if (factor > 0.002f) {
            // 非场景样式同样消费元素偏移：与场景钟、hook 三处同口径，只平移不替换基值；
            // 防烧屏漂移与 hook applyStaticClock 一致，编辑中归零
            val clockOff = stateOffset(ElementLayout.CLOCK, SceneState.AOD)
            val clockDrift = if (driftFrozen()) 0f else AodDrift.offsetY(SystemClock.uptimeMillis())
            val clockLayer = canvas.save()
            canvas.translate(clockOff.dx * w, (clockOff.dy + clockDrift) * h)
            if (!editDelegate.drawClockOverride(
                    canvas, w, h, timeText, dateText, surfaceState = SceneState.AOD,
                    infoBatteryPercent = batteryPercent(), infoBatteryEnabled = aodInfoBattery,
                    sceneCapsule = previewSceneCapsule(),
                )
            ) {
                drawClockBlock(canvas, centerX, centerY, base, timeColor, 0.58f)
            }
            canvas.restoreToCount(clockLayer)
        }
        editDelegate.drawContent(canvas, w, h, SceneState.AOD)

        if (layer >= 0) canvas.restoreToCount(layer)
    }

    private fun drawAodFrame(canvas: Canvas, w: Float, h: Float) {
        val frame = r(dp(22f), dp(26f), w - dp(22f), h - dp(26f))
        val radius = if (style.id == AodStyleCatalog.ID_HANDPAINT) dp(28f) else dp(24f)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = dp(1f)
        stroke.shader = null
        stroke.color = when (style.id) {
            AodStyleCatalog.ID_SAIL -> 0x2EC9A227
            AodStyleCatalog.ID_HANDPAINT -> 0x59E8D8B0
            else -> 0x1FFFFFFF
        }
        stroke.pathEffect = if (style.id == AodStyleCatalog.ID_HANDPAINT) {
            DashPathEffect(floatArrayOf(dp(7f), dp(6f)), 0f)
        } else {
            null
        }
        canvas.drawRoundRect(frame, radius, radius, stroke)
        stroke.pathEffect = null

        if (style.id == AodStyleCatalog.ID_SAIL) {
            radial(canvas, w / 2f, h - dp(30f), w * 0.50f, alphaColor(0xFFC9A227.toInt(), 0.16f), 0x00C9A227)
        }
    }

    // ---------------------------------------------------------------- 锁屏态

    private fun drawLock(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255f).toInt())
        } else {
            -1
        }

        val lockClockOff = stateOffset(ElementLayout.CLOCK, SceneState.LOCK)
        val lockClockLayer = canvas.save()
        canvas.translate(lockClockOff.dx * w, lockClockOff.dy * h)
        if (!editDelegate.drawClockOverride(canvas, w, h, timeText, dateText, surfaceState = SceneState.LOCK)) {
            val lockBase = com.coloros16.liquidglass.engine.ClockAnchorCompose.baseOf(EditSurface.LOCK)
            drawClockBlock(canvas, w * lockBase.centerX, h * lockBase.centerY, h * 0.152f * lockBase.scale, 0xFFF3F6F9.toInt(), 0.66f)
        }
        canvas.restoreToCount(lockClockLayer)
        drawLockOverlay(canvas, w, h, 1f)

        if (layer >= 0) canvas.restoreToCount(layer)
    }

    // ---------------------------------------------------------------- 桌面态

    private fun drawHome(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255f).toInt())
        } else {
            -1
        }

        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val chromeAlpha = if (effEdge == null) 1f else layers.homeAlpha
        val geo = homeGeometry(w, h)
        val chrome = canvas.saveLayerAlpha(0f, 0f, w, h, (chromeAlpha * 255).toInt())
        drawHomeWeather(canvas, w, h)
        drawHomeDots(canvas, geo)
        drawDock(canvas, geo)
        canvas.restoreToCount(chrome)
        drawAppGrid(canvas, geo, iconEntranceElapsedMs())

        if (layer >= 0) canvas.restoreToCount(layer)
    }

    // ---------------------------------------------------------------- 连续场景

    private fun drawSceneWorld(canvas: Canvas, w: Float, h: Float, spec: AodSceneSpec) {
        val u = if (scrubP >= 0f) {
            scrubP
        } else {
            SceneTimeline.uOf(edge, t, scene, SCENE_PLAY_CURVE)
        }
        sampleLayers()
        logPreviewFrame()
        logSceneWorld(spec)
        aodLayerAlpha = layers.aodAlpha
        contentGate = 1f
        windowClipped = false
        sailFade.reset()
        if (spec.lens) {
            drawSailScene(canvas, w, h, u, spec)
            return
        }
        if (spec.moon) {
            drawMoonScene(canvas, w, h)
            return
        }
        if (spec.photo != null) {
            drawPhotoScene(canvas, w, h, u, spec)
            return
        }
        if (spec.handPaintStyle > 0) {
            drawHandPaintScene(canvas, w, h, u, spec)
            return
        }
        if (spec.portrait) {
            drawPortraitScene(canvas, w, h)
            return
        }
        sceneSample.sample(spec.contract, u)

        val sky = backdropSource()
        logBackdrop("scene-sky", sky)
        if (sky != null) {
            // 只有模块自绘的场景底图跟相机走；用户照片与系统壁纸是实景，不做视差
            val parallax = if (sky === sceneSky) 1f else 0f
            drawBitmapCover(
                canvas, sky, w, h,
                wallpaperZoom(),
                (0.5f - sceneSample.cameraX) * w * 0.05f * parallax,
                (0.5f - sceneSample.cameraY) * h * 0.03f * parallax,
            )
            drawTargetWallpaper(canvas, w, h, wallpaperZoom(), 0f, 0f, sky)
        } else {
            drawSceneSky(canvas, w, h, u)
            drawMilkyWay(canvas, w, h)
            drawSceneStars(canvas, w, h)
        }

        // 云/山/月是场景底图的自绘部分，只有底图确实是它时才叠
        if (sky === sceneSky) {
            val world = canvas.save()
            canvas.scale(wallpaperZoom(), wallpaperZoom(), w / 2f, h / 2f)
            drawClouds(canvas, w, h, SceneSkyMath.CLOUD_BACK_LAYER_STRENGTH, 0)
            drawMountains(canvas, w, h, u)
            if (layers.aodAlpha > 0.002f) {
                val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (layers.aodAlpha * 255f).toInt())
                sceneSample.elements.getOrNull(0)?.let { drawSceneMoon(canvas, w, h, it) }
                canvas.restoreToCount(layer)
            }
            drawClouds(canvas, w, h, SceneSkyMath.CLOUD_FRONT_LAYER_STRENGTH, 1)
            canvas.restoreToCount(world)
        }

        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = alphaColor(0xFF02040A.toInt(), layers.dim)
        canvas.drawRect(0f, 0f, w, h, fill)

        if (layers.lockAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (layers.lockAlpha * 255f).toInt())
            canvas.scale(layers.lockScale, layers.lockScale, w / 2f, h * 0.40f)
            drawLockOverlay(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }

        if (layers.homeAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (layers.homeAlpha * 255f).toInt())
            canvas.scale(layers.homeScale, layers.homeScale, w / 2f, h * 0.52f)
            drawSceneHomeIcons(canvas, w, h, 1f)
            drawSceneHomeDock(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }

        drawSceneClock(canvas, w, h)
        val chrome = maxOf(layers.lockAlpha, layers.homeAlpha)
        if (chrome > 0.002f) drawGestureBar(canvas, w, h, chrome)
        drawVignette(canvas, w, h)
    }

    /**
     * 手绘增强版：完整轨迹按进度累积重放，停笔已在解析期折叠故不含停顿。
     *
     * 息屏态自播一遍；转场/拖动期按整轨进度 u 直接求值，与 scrub 1:1。
     * 轨迹未就绪时画底不画花，就绪回调触发重绘。
     */
    private fun drawHandPaintScene(canvas: Canvas, w: Float, h: Float, u: Float, spec: AodSceneSpec) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val shade = AodSketch.shade(layers.aodAlpha)
        if (shade < 255) {
            val backdrop = backdropSource()
            logBackdrop("handpaint", backdrop)
            drawEffectBackdrop(canvas, w, h, backdrop, effEdge, if (scrubP >= 0f) scrubT else t)
            fill.style = Paint.Style.FILL
            fill.shader = null
            fill.color = alphaColor(0xFF02040A.toInt(), layers.dim)
            canvas.drawRect(0f, 0f, w, h, fill)
        }
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = shade shl 24
        canvas.drawRect(0f, 0f, w, h, fill)

        val now = SystemClock.uptimeMillis()
        val playing = effEdge == null && scrubP < 0f && scene == SceneState.AOD
        val style = spec.handPaintStyle
        val silks = sketchSilks ?: handPaintSilks
        val silk = silks?.firstOrNull()
        var handPaintPending = 0
        if (silk == null) {
            logHandPaint("pending style=$style loading=$handPaintLoading")
        } else {
            // 防烧屏：只平移笔迹小图，压暗底图不动；与 hook 世界层同一漂移权重。
            val drift = if (driftFrozen()) 0f else {
                AodDrift.offsetY(now) *
                    AodClockEntry.weightOf(effEdge, if (scrubP >= 0f) scrubT else t, scene)
            }
            val paintOff = elementOffsetAt(ElementLayout.PAINT, effEdge, if (scrubP >= 0f) scrubT else t)
            val rect = handPaintRect(w, h, drift, paintOff)
            val r = ensureHandPaintRenderer(rect[2])
            if (r == null) {
                logHandPaint("renderer-null style=$style side=${rect[2]}")
            } else {
                // 设备款可能是多条丝线：厂商按 TotalFrames 顺序接力，求值侧同源处理。
                val usable = silks.orEmpty().filter { it.points.isNotEmpty() }.ifEmpty { listOf(silk) }
                val totalPoints = usable.sumOf { it.points.size }
                val progress = if (playing) {
                    val totalFrames = HandPaintGeometry.totalFrames(usable)
                    if (HandPaintTimeline.start(handPaintPlay, style, now, totalPoints, totalFrames)) {
                        Lg.i(
                            TAG,
                            "handpaint start style=$style silks=${usable.size} points=$totalPoints " +
                                "dur=${handPaintPlay.durationMs}ms",
                        )
                    }
                    HandPaintTimeline.progressAt(handPaintPlay, now)
                } else {
                    HandPaintTimeline.stop(handPaintPlay)
                    1f
                }
                val added = r.advance(style, usable, progress)
                handPaintPending = r.pending()
                if (added > 0) {
                    logHandPaint(
                        "style=$style added=$added drawn=${r.drawn()}/$totalPoints " +
                            "pend=$handPaintPending p=${"%.3f".format(progress)}",
                    )
                }
                if (handPaintPending == 0 && r.drawn() >= totalPoints &&
                    (style != handPaintDoneStyle || handPaintPlay.originMs != handPaintDoneOrigin)
                ) {
                    handPaintDoneStyle = style
                    handPaintDoneOrigin = handPaintPlay.originMs
                    Lg.i(
                        TAG,
                        "handpaint done style=$style drawn=${r.drawn()}/$totalPoints " +
                            "p=${"%.3f".format(progress)} playing=$playing",
                    )
                }
                r.present(canvas, rect[0], rect[1], rect[2], layers.aodAlpha.coerceIn(0f, 1f))
            }
        }

        val lockHome = effEdge == TransitionEdge.LOCK_TO_HOME || effEdge == TransitionEdge.HOME_TO_LOCK
        val lockAlpha = layers.lockAlpha * contentGate
        if (lockAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (lockAlpha * 255f).toInt())
            val scale = if (lockHome) 1f else layers.lockScale
            canvas.scale(scale, scale, w / 2f, h * 0.40f)
            drawLockOverlay(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }
        val homeAlpha = layers.homeAlpha * contentGate
        if (homeAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (homeAlpha * 255f).toInt())
            val scale = if (lockHome || iconEntranceElapsedMs() >= 0L) 1f else layers.homeScale
            canvas.scale(scale, scale, w / 2f, h * 0.52f)
            drawSceneHomeIcons(canvas, w, h, 1f)
            drawSceneHomeDock(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }

        drawHandPaintClock(canvas, w, h, playing && silk != null, now)
        val chrome = maxOf(lockAlpha, homeAlpha)
        if (chrome > 0.002f) drawGestureBar(canvas, w, h, chrome)
        logHandPaintLayers(lockAlpha, homeAlpha, silk != null)
        // 单帧补画有点数预算，未补完必须续帧，否则预览会停在半幅
        if (silk != null && (handPaintPending > 0 ||
                (playing && HandPaintTimeline.needsFrame(handPaintPlay, now)))
        ) {
            postInvalidateOnAnimation()
        }
    }

    /** 手绘层可见度诊断：锁屏/桌面内容层是否真的画了，轨迹在不在。 */
    private fun logHandPaintLayers(lockAlpha: Float, homeAlpha: Float, hasSilk: Boolean) {
        val now = SystemClock.uptimeMillis()
        val key = "${(lockAlpha * 20f).toInt()}|${(homeAlpha * 20f).toInt()}|$hasSilk"
        if (key == handPaintLayerLogKey && now - handPaintLayerLogAt < 1500L) return
        handPaintLayerLogKey = key
        handPaintLayerLogAt = now
        Lg.i(
            TAG,
            "handpaint layers lock=${"%.3f".format(lockAlpha)} home=${"%.3f".format(homeAlpha)} " +
                "silk=$hasSilk gate=${"%.3f".format(contentGate)} scene=$scene",
        )
    }

    /** 手绘贴图矩形：官方 dp 见方小图，中心落在屏高定比例处，与 hook 同源换算。 */
    private fun handPaintRect(
        w: Float,
        h: Float,
        drift: Float = 0f,
        offset: ElementOffset = ElementOffset.ZERO,
    ): FloatArray =
        HandPaintGeometry.presentRect(
            HandPaintSource.canvasPx(density),
            HandPaintSource.CENTER_Y + drift + offset.dy,
            w,
            h,
            0.5f + offset.dx,
        )

    /** 手绘时钟：笔画重放到官方延迟才淡入；透明期仍求值以推进位姿，只是不画。 */
    private fun drawHandPaintClock(canvas: Canvas, w: Float, h: Float, playing: Boolean, now: Long) {
        val fade = if (playing && handPaintPlay.running) {
            HandPaintSource.clockFadeAt(now - handPaintPlay.originMs)
        } else {
            1f
        }
        if (fade > 0.002f) {
            val layer = if (fade < 0.999f) {
                canvas.saveLayerAlpha(0f, 0f, w, h, (fade * 255f).toInt())
            } else {
                -1
            }
            drawSceneClock(canvas, w, h)
            if (layer >= 0) canvas.restoreToCount(layer)
        } else {
            logHandPaint("clock-wait fade=0 elapsed=${now - handPaintPlay.originMs}ms")
        }
    }

    /** 累积渲染器按贴图边长建一次，边长变了才重建（不按整屏短边，避免小图放大发虚）。 */
    private fun ensureHandPaintRenderer(drawSide: Float): HandPaintRenderer? {
        val side = drawSide.toInt().coerceIn(1, HandPaintRenderer.MAX_SIDE)
        val existing = handPaintRenderer
        if (existing != null && handPaintSide == side) return existing
        runCatching { existing?.close() }
        val created = runCatching { HandPaintRenderer(side) }.getOrNull() ?: run {
            Lg.w(TAG, "handpaint renderer create failed side=$side")
            return null
        }
        handPaintRenderer = created
        handPaintSide = side
        return created
    }

    private fun logHandPaint(msg: String) {
        val now = SystemClock.uptimeMillis()
        if (now - lastHandPaintLogAt < 500L) return
        lastHandPaintLogAt = now
        Lg.i(TAG, "handpaint $msg")
    }

    /**
     * 世界层圆心：取样式锚点。
     *
     * 内容与时钟是两个独立编辑对象，圆心不叠加时钟的编辑偏移，
     * 否则挪动时钟会把镜片/照片一起带走，交接时内容跟着位移。
     */
    private fun worldCenter(isLens: Boolean, anchor: ContentAnchor?): Pair<Float, Float> =
        if (isLens) WorldCenterPolicy.lensCenter(anchor) else WorldCenterPolicy.photoCenter(anchor)

    /** 启航：圆形镜片展示旋转壁纸，展开时铺满整屏并交接到锁屏内容。 */
    private fun drawSailScene(canvas: Canvas, w: Float, h: Float, u: Float, spec: AodSceneSpec) {
        val lensCenter = worldCenter(true, spec.contentAnchor)
        // 拖动按手指方向取有向边：位置式取样会让反向拖动倒放成另一条边
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        val lensOff = elementOffsetAt(ElementLayout.LENS, effEdge, effT)
        val aodX = lensCenter.first + lensOff.dx
        val sailDrift = if (driftFrozen()) 0f else AodDrift.offsetY(SystemClock.uptimeMillis())
        val aodY = lensCenter.second + lensOff.dy + sailDrift
        val expanded = SailLensMotion.expandedScale(h / w)
        if (effEdge != null) {
            SailLensMotion.sample(
                effEdge, effT, aodX, aodY, expanded, lensPose,
                direct = scrubP >= 0f, spinDeg = lensTransitionAngle,
            )
        } else {
            SailLensMotion.sampleStatic(scene, aodX, aodY, expanded, lensPose)
        }

        val backdrop = backdropSource()
        logBackdrop("lens", backdrop)
        drawEffectBackdrop(canvas, w, h, backdrop, effEdge, effT)
        drawBlurClearLayer(canvas, w, h, effEdge, effT)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = alphaColor(0xFF02040A.toInt(), layers.dim)
        canvas.drawRect(0f, 0f, w, h, fill)

        SailLensMotion.fade(effEdge, effT, sailFade)
        aodLayerAlpha = SailLensMotion.wallpaperVisibility(
            effEdge, effT, if (effEdge == null) layers.aodAlpha else sailFade.aodAlpha,
        )
        contentGate = 1f
        windowClipped = true
        if (aodLayerAlpha > 0.002f) {
            lensSpinning = lensSpinActive()
            com.coloros16.liquidglass.engine.effect.AodMotion.evaluate(
                SystemClock.uptimeMillis(), allowAodDynamic, aodColorMix, aodRotateSpeed, aodPhotoTilt, aodMotion,
            )
            snapshot.colorMix = aodMotion.colorMix
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (aodLayerAlpha * 255f).toInt())
            val alignment = SailLensMotion.wallpaperAlignment(effEdge, effT)
            SailLensMotion.alignWallpaperPose(lensPose, effEdge, alignment)
            lensPose.distortion = SailLensMotion.transitionDistortion(effEdge, lensPose.scale, lensPose.distortion)
            lensPose.blur = SailLensMotion.lensBlur(effEdge, effT, lensPose.blur)
            drawLensCurtain(canvas, w, h)
            lensPose.angleDeg = if (effEdge == null) lensAngleDeg
                else SailLensMotion.wallpaperAngle(effEdge, effT, lensTransitionAngle)
            val lensZoom = SailLensMotion.wallpaperSampleZoom(lensPose.scale, wallpaperZoom(), alignment)
            lensRenderer.draw(
                canvas, w, h, lensPose, lensZoom,
                colorMix = aodMotion.colorMix * (1f - alignment),
            )
            fill.color = alphaColor(0xFF02040A.toInt(), layers.dim * SailLensMotion.lensDimFactor(effEdge, effT))
            canvas.drawRect(0f, 0f, w, h, fill)
            canvas.restoreToCount(layer)
        }

        val lockHome = effEdge == TransitionEdge.LOCK_TO_HOME || effEdge == TransitionEdge.HOME_TO_LOCK
        ContentWindow.lens(lensPose, w, h, contentWindow)
        val lockAlpha = layers.lockAlpha * contentGate
        if (lockAlpha > 0.002f) {
            val layer = canvas.save()
            val clip = clipContentWindow(canvas, w, h, contentWindow)
            val scale = if (lockHome) 1f else layers.lockScale
            canvas.scale(scale, scale, w / 2f, h * 0.40f)
            drawLockOverlay(canvas, w, h, 1f)
            canvas.restoreToCount(clip)
            canvas.restoreToCount(layer)
        }

        val homeAlpha = layers.homeAlpha * contentGate
        if (homeAlpha > 0.002f) {
            val layer = canvas.save()
            val clip = clipContentWindow(canvas, w, h, contentWindow)
            val scale = if (lockHome || iconEntranceElapsedMs() >= 0L) 1f else layers.homeScale
            canvas.scale(scale, scale, w / 2f, h * 0.52f)
            drawSceneHomeIcons(canvas, w, h, 1f)
            drawSceneHomeDock(canvas, w, h, 1f)
            canvas.restoreToCount(clip)
            canvas.restoreToCount(layer)
        }

        drawSceneClock(canvas, w, h)
        val chrome = maxOf(lockAlpha, homeAlpha)
        if (chrome > 0.002f) drawGestureBar(canvas, w, h, chrome)
        logContentWindow("lens", lockAlpha, homeAlpha)
    }

    /**
     * 跟随壁纸（月球）：黑底 + 与壁纸服务同源的月面球体。
     *
     * 机位、半径、视场、自转与光照全部取引擎真值，与 hook 世界层逐项一致。
     */
    private fun drawMoonScene(canvas: Canvas, w: Float, h: Float) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        val superScene = Scene3DKind.fromStyle(styleId)
        if (superScene == null) {
            val backdrop = if (followsWallpaperStyle() && !aodFollowsHomeWallpaper()) {
                wallpaperOf(SceneState.AOD)
            } else backdropSource()
            logBackdrop("moon", backdrop)
            drawEffectBackdrop(canvas, w, h, backdrop, effEdge, effT)
        }

        // 整屏压暗先落底、月球后画：球体是内容（与时钟同级），吃满压暗会与黑底不可分。
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = alphaColor(0xFF02040A.toInt(), layers.dim)
        canvas.drawRect(0f, 0f, w, h, fill)

        // 来源不是桌面壁纸时画所选静态壁纸（压暗），不叠月面：与 hook 侧取图同口径。
        if (superScene == null && !aodFollowsHomeWallpaper()) {
            val key = "moon-skip|$styleId|${aodWallpaperSource()}|${homeIsLiveWallpaper()}"
            if (key != moonSkipKey) {
                moonSkipKey = key
                Lg.i(
                    TAG,
                    "moon-skip source=${aodWallpaperSource()} style=$styleId live=${homeIsLiveWallpaper()}",
                )
            }
        }
        val sceneSource = superScene ?: scene3dKind()
        val today = LocalDate.now()
        if (today != moonLightDay || sceneSource != lightKind) {
            moonLightDay = today
            lightKind = sceneSource
            if (AodBodyScene.bodyOf(sceneSource) == Scene3DKind.MOON) {
                MoonScenePhrase.phaseLightDirection(LunarDate.dayOf(today), moonLight)
            } else AodBodyScene.planetLight(moonLight)
        }
        if (moonGate.due(effEdge, effT) || moonReadStyle != styleId) {
            moonReadStyle = styleId
            runCatching {
                val prefs = com.coloros16.liquidglass.App.serviceRef?.let(Prefs::remote) ?: Prefs.read(context)
                moonLock = prefs.getInt(Prefs.KEY_MOON_LOCK_LANDING, 0)
                moonHome = prefs.getInt(Prefs.KEY_MOON_HOME_LANDING, 0)
            }.onFailure { Lg.w(TAG, "moon landing unavailable", it) }
        }
        if (effEdge == null || scrubP >= 0f) moonTrack.reset()
        val moving = effEdge != null && moonTrack.update(effEdge, effT, aodLayerAlpha, moonLock, moonHome, moonLight)
        if (moving) aodLayerAlpha = moonTrack.alpha
        if (superScene != null || (aodLayerAlpha > 0.002f && aodFollowsHomeWallpaper())) {
            val layer = if (superScene != null || aodLayerAlpha >= 0.999f) canvas.save()
                else canvas.saveLayerAlpha(0f, 0f, w, h, (aodLayerAlpha * 255f).toInt())
            fill.style = Paint.Style.FILL
            fill.shader = null
            fill.color = Color.BLACK
            canvas.drawRect(0f, 0f, w, h, fill)
            val kind = AodBodyScene.bodyOf(sceneSource) ?: sceneSource
            val frame = if (moving && superScene == null) moonTrack.frame else previewFrame.also {
                MoonSceneHandoff.preview(scene, effEdge, effT, moonLock, moonHome, moonLight, it)
            }
            MoonSceneLanding.moonRotation(frame.pose.euler, moonRot)
            val drift = if (driftFrozen()) 0f else AodDrift.offsetY(SystemClock.uptimeMillis()) *
                AodClockEntry.weightOf(effEdge, effT, scene)
            canvas.translate(0f, drift * h)
            val texture = superPainter.draw(
                canvas, kind, w, h, frame.pose.pos, frame.fovDeg, moonRot, frame.pose.light,
                SceneTimeline.uOf(effEdge, effT, scene),
            )
            canvas.restoreToCount(layer)
            logMoon(kind, texture)
        }

        if (layers.lockAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (layers.lockAlpha * 255f).toInt())
            canvas.scale(layers.lockScale, layers.lockScale, w / 2f, h * 0.40f)
            drawLockOverlay(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }
        if (layers.homeAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (layers.homeAlpha * 255f).toInt())
            canvas.scale(layers.homeScale, layers.homeScale, w / 2f, h * 0.52f)
            drawSceneHomeIcons(canvas, w, h, 1f)
            drawSceneHomeDock(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }

        drawSceneClock(canvas, w, h)
        val chrome = maxOf(layers.lockAlpha, layers.homeAlpha)
        if (chrome > 0.002f) drawGestureBar(canvas, w, h, chrome)
        drawVignette(canvas, w, h)
    }

    private fun logMoon(kind: Scene3DKind?, texture: Boolean) {
        val now = SystemClock.uptimeMillis()
        val sceneId = kind?.id?.ifEmpty { "curve" } ?: "none"
        val key = "$sceneId|$texture|${(aodLayerAlpha * 20f).toInt()}"
        if (key == moonLogKey && now - moonLogAt < 1000L) return
        moonLogKey = key
        moonLogAt = now
        Lg.i(
            TAG,
            "moon-preview scene=$sceneId tex=$texture alpha=${"%.3f".format(aodLayerAlpha)} " +
                "fov=${MoonSceneCamera.FOV_AOD} state=$scene",
        )
    }

    /** 镜片黑幕只画圆外：圆内由镜片自身覆盖，全屏 fill 是每帧一次的无谓绘制。 */
    private fun drawLensCurtain(canvas: Canvas, w: Float, h: Float) {
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.BLACK
        val r = lensPose.scale * w
        if (r <= 0f) {
            canvas.drawRect(0f, 0f, w, h, fill)
            return
        }
        val cx = lensPose.centerX * w
        val cy = lensPose.centerY * h
        if (ContentWindow.coversScreen(r, cx, cy, w, h)) {
            logCurtain("skip-covered", r)
            return
        }
        curtainPath.reset()
        curtainPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        curtainPath.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.drawPath(curtainPath, fill)
        logCurtain("ring", r)
    }

    /** 黑幕专用路径：EVEN_ODD 挖圆孔，独立持有避免污染共享 circle 的 fillType。 */
    private val curtainPath = Path().apply { fillType = Path.FillType.EVEN_ODD }

    private var curtainLogKey: String? = null
    private var curtainLogAt = 0L

    private fun logCurtain(mode: String, radius: Float) {
        val now = SystemClock.uptimeMillis()
        val key = "$mode|${(radius / 40f).toInt()}"
        if (key == curtainLogKey && now - curtainLogAt < 800L) return
        curtainLogKey = key
        curtainLogAt = now
        Lg.i(TAG, "lens-curtain mode=$mode r=${"%.1f".format(radius)} a=${"%.3f".format(aodLayerAlpha)}")
    }

    private val contentWindow = ContentWindow.Window()
    private var contentWindowLogKey: String? = null
    private var contentWindowLogAt = 0L

    /** 把内容层裁进特效窗口；NONE 时只 save 不裁，保持不接管样式的原行为。 */
    private fun clipContentWindow(canvas: Canvas, w: Float, h: Float, win: ContentWindow.Window): Int {
        val save = canvas.save()
        when (win.shape) {
            ContentWindow.Shape.NONE -> Unit
            ContentWindow.Shape.CIRCLE -> {
                circle.reset()
                circle.addCircle(win.centerX, win.centerY, win.radius, Path.Direction.CW)
                canvas.clipPath(circle)
            }

            ContentWindow.Shape.SQUARE -> {
                val half = win.side * 0.5f
                rect.set(win.centerX - half, win.centerY - half, win.centerX + half, win.centerY + half)
                circle.reset()
                circle.addRect(rect, Path.Direction.CW)
                if (win.angleDeg != 0f) {
                    rotateMatrix.setRotate(win.angleDeg, win.centerX, win.centerY)
                    circle.transform(rotateMatrix)
                }
                canvas.clipPath(circle)
            }
        }
        return save
    }

    private val rotateMatrix = android.graphics.Matrix()

    /** 裁切诊断：窗口形状与尺寸、内容层可见度，节流按量化档位。 */
    private fun logContentWindow(kind: String, lockAlpha: Float, homeAlpha: Float) {
        if (lockAlpha <= 0.002f && homeAlpha <= 0.002f) return
        val now = SystemClock.uptimeMillis()
        val size = if (contentWindow.shape == ContentWindow.Shape.CIRCLE) contentWindow.radius else contentWindow.side
        val key = "$kind|${contentWindow.shape}|${(size / 20f).toInt()}|" +
            "${(lockAlpha * 10f).toInt()}|${(homeAlpha * 10f).toInt()}"
        if (key == contentWindowLogKey && now - contentWindowLogAt < 800L) return
        contentWindowLogKey = key
        contentWindowLogAt = now
        Lg.i(
            TAG,
            "content-window kind=$kind shape=${contentWindow.shape} size=${"%.1f".format(size)}" +
                " center=${"%.1f".format(contentWindow.centerX)},${"%.1f".format(contentWindow.centerY)}" +
                " lock=${"%.3f".format(lockAlpha)} home=${"%.3f".format(homeAlpha)}",
        )
    }

    /**
     * 照片类息屏：绿幕帧当内容窗口，方形网格从时钟位置展开铺满整屏。
     * 网格外用黑色收口，内容取同框壁纸（息屏期按样式模糊）。
     */
    private fun drawPhotoScene(canvas: Canvas, w: Float, h: Float, u: Float, spec: AodSceneSpec) {
        val photo = spec.photo ?: return
        // 与启航同口径：漂移常驻在世界锚点里，静止与边端点才落在同一位置
        val drift = if (driftFrozen()) 0f else AodDrift.offsetY(SystemClock.uptimeMillis())
        val photoCenter = worldCenter(false, spec.contentAnchor)
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        // 照片网格的元素偏移：只平移网格中心，锚点与尺寸不变（与 hook 同口径）。
        val photoOff = elementOffsetAt(ElementLayout.PHOTO, effEdge, effT)
        val anchorX = photoCenter.first - 0.5f
        val anchorY = 0.5f - (photoCenter.second + drift)

        val aspect = h / w
        val paired = PhotoStyleMotion.pairedActive(photo.id, framePair, framePhoto != null)
        if (effEdge == null) {
            PhotoStyleMotion.sampleStatic(photo, scene, aspect, anchorX, anchorY, photoMotion, paired)
            // 预览在进度到 1 的那一帧直接落静止，边内路径收不到 t=1.0 ⇒ 落位首帧补一条端点帧
            val last = photoFrameLastEdge
            if (last != null && scrubP < 0f && scene == last.to) {
                photoFrameLastEdge = null
                logPhotoFrame(last, 1f, photo.id, photoMotion.v)
            }
        } else {
            PhotoStyleMotion.sample(photo, effEdge, effT, aspect, anchorX, anchorY, photoMotion, paired)
            photoFrameLastEdge = effEdge
        }
        logPhotoFrame(effEdge, effT, photo.id, photoMotion.v)

        contentGate = 1f
        windowClipped = true
        aodLayerAlpha = 1f

        val backdrop = backdropSource()
        logBackdrop("photo", backdrop)
        drawEffectBackdrop(canvas, w, h, backdrop, effEdge, effT)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = alphaColor(0xFF02040A.toInt(), layers.dim)
        canvas.drawRect(0f, 0f, w, h, fill)

        updatePhotoFrame(photo)
        val frame = photoFrame
        if (frame != null) {
            val pair = if (paired) framePhoto else null
            com.coloros16.liquidglass.engine.effect.AodMotion.evaluate(
                SystemClock.uptimeMillis(), allowAodDynamic, aodColorMix, aodRotateSpeed, aodPhotoTilt, aodMotion,
            )
            snapshot.colorMix = aodMotion.colorMix
            val tilt = if (scene == SceneState.AOD && effEdge == null && PhotoStyleMotion.tiltEnabled(photo.id)) {
                aodMotion.photoTiltDeg
            } else {
                0f
            }
            val values = photoMotion.v
            val savedRotation = values[PhotoStyle.SLOT_ROTATION]
            values[PhotoStyle.SLOT_ROTATION] = savedRotation + tilt
            val photoAlpha = values[PhotoStyle.SLOT_PHOTO_ALPHA]
            val reveal = if (photoAlpha < 0.999f) {
                captureRevealTarget(canvas, w, h, effEdge, photoAlpha)
            } else {
                logReveal("off alpha=${"%.3f".format(photoAlpha)}", "off")
                null
            }
            photoRenderer.draw(
                canvas, w, h, values, frame, style.accent,
                layers.dim * (1f - photoMotion.ratios[SceneState.AOD.ordinal]),
                values[PhotoStyle.SLOT_BLUR],
                wallpaperZoom(),
                pair, frameCropX, frameCropY, frameCropSize, frameCropAngle,
                revealPhoto = reveal,
                centerDx = photoOff.dx,
                centerDy = photoOff.dy,
                galaxy = GalaxyLight.weight(photo.id, photoMotion.ratios[SceneState.AOD.ordinal]),
            )
            values[PhotoStyle.SLOT_ROTATION] = savedRotation
        }
        val lockHome = effEdge == TransitionEdge.LOCK_TO_HOME || effEdge == TransitionEdge.HOME_TO_LOCK
        ContentWindow.photo(photoMotion.v, w, h, contentWindow, photoOff.dx, photoOff.dy)
        val lockAlpha = layers.lockAlpha * contentGate
        if (lockAlpha > 0.002f) {
            val layer = canvas.save()
            val clip = clipContentWindow(canvas, w, h, contentWindow)
            val scale = if (lockHome) 1f else layers.lockScale
            canvas.scale(scale, scale, w / 2f, h * 0.40f)
            drawLockOverlay(canvas, w, h, 1f)
            canvas.restoreToCount(clip)
            canvas.restoreToCount(layer)
        }

        val homeAlpha = layers.homeAlpha * contentGate
        if (homeAlpha > 0.002f) {
            val layer = canvas.save()
            val clip = clipContentWindow(canvas, w, h, contentWindow)
            val scale = if (lockHome || iconEntranceElapsedMs() >= 0L) 1f else layers.homeScale
            canvas.scale(scale, scale, w / 2f, h * 0.52f)
            drawSceneHomeIcons(canvas, w, h, 1f)
            drawSceneHomeDock(canvas, w, h, 1f)
            canvas.restoreToCount(clip)
            canvas.restoreToCount(layer)
        }

        drawSceneClock(canvas, w, h)
        val chrome = maxOf(lockAlpha, homeAlpha)
        if (chrome > 0.002f) drawGestureBar(canvas, w, h, chrome)
        logContentWindow("photo", lockAlpha, homeAlpha)
    }

    /**
     * 人像绘影：用户照片整屏 cover，锁屏↔桌面按官方 425ms 缩放（1.1→1.0）。
     *
     * 画布精修在外部应用内未取证，按既有裁决用照片 cover 铺满；官方周/农历/电池/通知
     * 多行布局不在预览首版，时钟只画时间+日期（待 E3 精修）。
     */
    private fun drawPortraitScene(canvas: Canvas, w: Float, h: Float) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        val backdrop = stylePhoto ?: backdropSource()
        logBackdrop("portrait", backdrop)
        if (backdrop != null) {
            drawBitmapCover(canvas, backdrop, w, h, portraitScale(effEdge, effT), 0f, 0f)
        } else {
            fill.style = Paint.Style.FILL
            fill.shader = null
            fill.color = 0xFF02040A.toInt()
            canvas.drawRect(0f, 0f, w, h, fill)
        }
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = alphaColor(0xFF02040A.toInt(), layers.dim)
        canvas.drawRect(0f, 0f, w, h, fill)

        val lockHome = effEdge == TransitionEdge.LOCK_TO_HOME || effEdge == TransitionEdge.HOME_TO_LOCK
        val lockAlpha = layers.lockAlpha
        if (lockAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (lockAlpha * 255f).toInt())
            val scale = if (lockHome) 1f else layers.lockScale
            canvas.scale(scale, scale, w / 2f, h * 0.40f)
            drawLockOverlay(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }

        val homeAlpha = layers.homeAlpha
        if (homeAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (homeAlpha * 255f).toInt())
            val scale = if (lockHome || iconEntranceElapsedMs() >= 0L) 1f else layers.homeScale
            canvas.scale(scale, scale, w / 2f, h * 0.52f)
            drawSceneHomeIcons(canvas, w, h, 1f)
            drawSceneHomeDock(canvas, w, h, 1f)
            canvas.restoreToCount(layer)
        }

        drawSceneClock(canvas, w, h)
        val chrome = maxOf(lockAlpha, homeAlpha)
        if (chrome > 0.002f) drawGestureBar(canvas, w, h, chrome)
        drawVignette(canvas, w, h)
    }

    /** 人像绘影缩放：锁屏静止 1.1、桌面落位 1.0；锁屏↔桌面按官方 425ms 曲线求值。 */
    private fun portraitScale(effEdge: TransitionEdge?, effT: Float): Float {
        if (effEdge == TransitionEdge.LOCK_TO_HOME || effEdge == TransitionEdge.HOME_TO_LOCK) {
            val elapsed = if (effEdge == TransitionEdge.LOCK_TO_HOME) {
                (effT * PortraitSource.TRANSITION_MS).toLong()
            } else {
                ((1f - effT) * PortraitSource.TRANSITION_MS).toLong()
            }
            return PortraitSource.frameAt(elapsed).scale
        }
        val from = if (effEdge != null) effEdge.from else scene
        val to = if (effEdge != null) effEdge.to else scene
        val fromScale = if (from == SceneState.LOCK) PortraitSource.LOCK_SCALE else PortraitSource.REST_SCALE
        val toScale = if (to == SceneState.LOCK) PortraitSource.LOCK_SCALE else PortraitSource.REST_SCALE
        return fromScale + (toScale - fromScale) * effT
    }

    /** 照片揭开目标层快照：photoAlpha<1 时色键内容混向的目标态整屏画面（对齐 u_launcher_effect）。 */
    private fun captureRevealTarget(
        canvas: Canvas,
        w: Float,
        h: Float,
        effEdge: TransitionEdge?,
        revealAlpha: Float,
    ): Bitmap? {
        val target = effEdge?.to ?: scene
        if (target == SceneState.AOD) {
            logReveal("skip target=AOD", "aod")
            return null
        }
        val backdropId = System.identityHashCode(backdropSource())
        val key = "${target.name}:${w.toInt()}x${h.toInt()}:$backdropId:$useSystemWallpaper:$uiScale" +
            ":$lockWallpaperEffect:$lockSpecialEffect:$lockWallpaperIntensity:$effectLayerKey"
        val cached = revealCache
        if (cached != null && revealCacheKey == key) {
            if (!cached.isRecycled) {
                logReveal("hit target=$target alpha=${"%.3f".format(revealAlpha)}", key)
                return cached
            }
            photoRenderer.forgetReveal()
            revealCache = null
            revealCacheKey = null
            logReveal("stale target=$target 快照已回收，重建", "stale:$key")
        }
        val rw = (w / 2f).toInt().coerceAtLeast(2)
        val rh = (h / 2f).toInt().coerceAtLeast(2)
        val bitmap = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
        val off = Canvas(bitmap)
        off.scale(rw / w, rh / h)
        val backdrop = backdropSource()
        logBackdrop("reveal", backdrop)
        drawEffectBackdrop(off, w, h, backdrop, null, 0f, target)
        when (target) {
            SceneState.LOCK -> drawLockOverlay(off, w, h, 1f, 0f, frozen = true)
            SceneState.HOME -> Unit
            SceneState.AOD -> Unit
        }
        photoRenderer.forgetReveal()
        revealCache?.recycle()
        revealCache = bitmap
        revealCacheKey = key
        logReveal(
            "build target=$target alpha=${"%.3f".format(revealAlpha)} size=${rw}x$rh " +
                "lockFrozen=${target == SceneState.LOCK} backdrop=${backdrop != null}",
            key,
        )
        return bitmap
    }

    private var revealCache: Bitmap? = null
    private var revealCacheKey: String? = null
    private var revealLogKey: String? = null
    private var revealLogAt = 0L

    private var photoFrameAtEdge: TransitionEdge? = null
    private var photoFrameAt = 0L
    private var photoFrameDoneEdge: TransitionEdge? = null
    private var photoFrameLastEdge: TransitionEdge? = null

    /**
     * 照片八通道逐帧诊断：槽位顺序同 `PhotoStyle.SLOT_*`，与 hook 的 `world-photo-ch` 一一对应。
     *
     * 边内 120ms 一条；每条边端点额外放行一次（静止态不打，避免逐帧刷屏）。
     */
    private fun logPhotoFrame(edge: TransitionEdge?, t: Float, styleId: Int, v: FloatArray) {
        if (edge == null || v.size < 8) return
        val msg = "edge=${edge.name} t=${"%.3f".format(t)} pid=$styleId " +
            "ph=${"%.2f".format(v[0])}/${"%.2f".format(v[1])}/${"%.2f".format(v[2])}/" +
            "${"%.2f".format(v[3])}/${"%.2f".format(v[4])}/${"%.2f".format(v[5])}/" +
            "${"%.2f".format(v[6])}/${"%.3f".format(v[7])}"
        val mode = if (scrubP >= 0f) "scrub" else "play"
        val now = SystemClock.uptimeMillis()
        if (t < 0.999f) {
            if (photoFrameDoneEdge == edge) photoFrameDoneEdge = null
            if (photoFrameAtEdge == edge && now - photoFrameAt < PREVIEW_FRAME_IN_EDGE_MS) return
            photoFrameAtEdge = edge
            photoFrameAt = now
            Lg.i(TAG, "photo-frame: mode=$mode $msg")
            return
        }
        if (photoFrameDoneEdge == edge) return
        photoFrameDoneEdge = edge
        Lg.i(TAG, "photo-frame: mode=$mode $msg")
    }

    /** 揭开层诊断：按目标态与快照身份节流，换底图/换目标必打一条。 */
    private fun logReveal(msg: String, key: String) {
        val now = SystemClock.uptimeMillis()
        if (key == revealLogKey && now - revealLogAt < 800L) return
        revealLogKey = key
        revealLogAt = now
        Lg.i(TAG, "photo-reveal $msg")
    }

    private var enterZoomFrom = 0f
    private var enterZoomTo = 0f
    private var enterZoomStartMs = 0L
    private var zoomSettleFrom = 0f
    private var zoomSettleTo = 0f
    private var zoomSettleStartMs = 0L
    private var zoomSettleScheduled = false
    private val zoomSettleTick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            zoomSettleScheduled = false
            if (zoomSettleFrom <= 0f && enterZoomFrom <= 0f) return
            if (!isAttachedToWindow) {
                zoomSettleFrom = 0f
                return
            }
            // 出边没在跑时不得走这条：起点是旧的 zoomSettleStartMs ⇒ 恒 done，
            // 会每帧刷一条 from=0.0 的假 settle 日志，还踩住节流窗把入边中间帧全吃掉
            if (zoomSettleFrom > 0f) {
                val elapsed = SystemClock.uptimeMillis() - zoomSettleStartMs
                if (WallpaperZoomSettle.done(elapsed)) {
                    logZoomSettle(zoomSettleTo, 1f, true)
                    zoomSettleFrom = 0f
                } else {
                    logZoomSettle(wallpaperZoom(), WallpaperZoomSettle.progress(elapsed), false)
                }
            }
            if (enterZoomFrom > 0f) {
                val el = SystemClock.uptimeMillis() - enterZoomStartMs
                if (WallpaperZoomSettle.done(el)) {
                    logZoomSettle(enterZoomTo, 1f, true, enter = true)
                    enterZoomFrom = 0f
                } else {
                    logZoomSettle(wallpaperZoom(), WallpaperZoomSettle.progress(el), false, enter = true)
                }
            }
            invalidate()
            if (zoomSettleFrom > 0f || enterZoomFrom > 0f) scheduleZoomSettle()
        }
    }

    private fun scheduleZoomSettle() {
        if (zoomSettleScheduled) return
        zoomSettleScheduled = true
        Choreographer.getInstance().postFrameCallback(zoomSettleTick)
    }

    /**
     * 落位补间：边末缩放与目标静止态缩放不同时补一段，两个口径都不改。
     *
     * 边内 LOCK↔HOME 恒 1.1、静止桌面 1.0，直接交接会跳 9.1%（上沿 120px）。
     */
    private val settleFromLayers = SystemSceneMotion.Layers()
    private val settleToLayers = SystemSceneMotion.Layers()

    /**
     * 入边补间：进边那一帧的缩放与上一静止态不同时补一段。
     *
     * 与落位补间对称 —— `HOME_TO_LOCK` 边内恒 1.1、HOME 静止 1.0，不补就是起始帧跳 10%。
     */
    private fun startEnterZoom(edge: TransitionEdge) {
        // 起点取该边起点态的引擎真值，不取「上一次见过的静止态」：
        // 后者在页面停过别的态之后会一直挂着，把两端同值的边也补成跳变
        SystemSceneMotion.sampleStatic(edge.from, settleFromLayers)
        SystemSceneMotion.sample(edge, 0f, settleToLayers)
        val fromZoom = settleFromLayers.wallpaperScale
        val toZoom = WallpaperZoomSettle.edgeZoom(edge, 0f, settleToLayers.wallpaperScale)
        if (!WallpaperZoomSettle.needed(fromZoom, toZoom)) {
            enterZoomFrom = 0f
            return
        }
        enterZoomFrom = fromZoom
        enterZoomTo = toZoom
        enterZoomStartMs = SystemClock.uptimeMillis()
        scheduleZoomSettle()
    }

    private fun startZoomSettle(prevEdge: TransitionEdge, progress: Float, target: SceneState) {
        SystemSceneMotion.sample(prevEdge, progress, settleFromLayers)
        SystemSceneMotion.sampleStatic(target, settleToLayers)
        val from = settleFromLayers
        val to = settleToLayers
        val fromZoom = WallpaperZoomSettle.edgeZoom(prevEdge, progress, from.wallpaperScale)
        if (!WallpaperZoomSettle.needed(fromZoom, to.wallpaperScale)) {
            zoomSettleFrom = 0f
            return
        }
        zoomSettleFrom = fromZoom
        zoomSettleTo = to.wallpaperScale
        zoomSettleStartMs = SystemClock.uptimeMillis()
        scheduleZoomSettle()
    }

    /** 当前壁纸缩放：补间期走补间值，其余取引擎分层真值。 */
    private fun wallpaperZoom(): Float {
        if (enterZoomFrom > 0f) {
            val elapsed = SystemClock.uptimeMillis() - enterZoomStartMs
            if (WallpaperZoomSettle.done(elapsed)) {
                enterZoomFrom = 0f
            } else {
                return WallpaperZoomSettle.zoomAt(enterZoomFrom, enterZoomTo, elapsed)
            }
        }
        if (zoomSettleFrom > 0f) {
            val elapsed = SystemClock.uptimeMillis() - zoomSettleStartMs
            return WallpaperZoomSettle.zoomAt(
                zoomSettleFrom, zoomSettleTo, elapsed,
            )
        }
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        return WallpaperZoomSettle.edgeZoom(effEdge, effT, layers.wallpaperScale)
    }

    private var zoomSettleLogAt = 0L
    private var enterZoomLogAt = 0L

    private fun logZoomSettle(zoom: Float, progress: Float, done: Boolean, enter: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        // 节流窗必须短于补间时长，否则整段只剩一条中间帧、逐帧验收无从取数；
        // 两条补间各用各的窗口，共用会让先跑的那条把后跑那条的中间帧吃掉
        val last = if (enter) enterZoomLogAt else zoomSettleLogAt
        if (!done && now - last < ZOOM_SETTLE_LOG_GAP_MS) return
        if (enter) enterZoomLogAt = now else zoomSettleLogAt = now
        val from = if (enter) enterZoomFrom else zoomSettleFrom
        val to = if (enter) enterZoomTo else zoomSettleTo
        // 入边/落位两条补间必须能分开认，否则「按锁屏键那一跳补没补」取证不到
        val tag = if (enter) "zoom-enter" else "zoom-settle"
        Lg.i(
            TAG,
            "$tag from=$from to=$to " +
                "zoom=${"%.4f".format(zoom)} p=${"%.3f".format(progress)} done=$done",
        )
    }

    /** 本次播放的边长，由控制端在 `clock.play` 同处写入，保证求值分母与时钟一致。 */
    var playbackEdgeMs: Long = 0L

    /** 本次播放的起点（uptime），内容退场按它算绝对 elapsed；0 = 未播放。 */
    var playbackStartMs: Long = 0L
    private var lockExitGeneration = 0L
    private var lockExitLastEased = -1f

    private var clockTailEdge: TransitionEdge? = null
    private var clockTailEdgeMs = 0L
    private var clockTailStartMs = 0L
    private var clockTailScheduled = false
    private val clockTailTick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            clockTailScheduled = false
            clockTailEdge ?: return
            if (!isAttachedToWindow) {
                clockTailEdge = null
                return
            }
            val elapsed = SystemClock.uptimeMillis() - clockTailStartMs
            if (AodClockEntry.tailDone(elapsed, clockTailEdgeMs)) {
                clockTailEdge = null
            }
            invalidate()
            if (clockTailEdge != null) scheduleClockTail()
        }
    }

    private fun scheduleClockTail() {
        if (clockTailScheduled) return
        clockTailScheduled = true
        Choreographer.getInstance().postFrameCallback(clockTailTick)
    }

    /** 当前时钟进场缩放：播放/拖动取引擎 layers.aodClockScale（单一真值），边末后按补尾进度，静止态=1。 */
    private fun clockEntryScale(): Float {
        if (clockTailEdge != null) {
            val elapsed = SystemClock.uptimeMillis() - clockTailStartMs
            return AodClockEntry.scaleAt(AodClockEntry.tailProgress(elapsed, clockTailEdgeMs))
        }
        return layers.aodClockScale
    }

    /** 取当前视频时间对应的帧；未解码时沿用上一帧，并按进度前后预取。 */
    private fun updatePhotoFrame(photo: PhotoStyle) {
        val sequence = photoSequence ?: return
        val index = photo.frameIndex(photoMotion.v[PhotoStyle.SLOT_VIDEO])
        sequence.frame(index)?.let { photoFrame = it }
        sequence.prefetch(
            intArrayOf(
                index + 1, index + 2, index + 3, index + 4,
                index - 1, index - 2, index - 3, index - 4,
            ),
        )
    }

    /**
     * 本帧求值用的边长。
     *
     * 全文件只允许这一处计算：转场层有三条入口（非 SCENE 的 `:752`、SCENE 的 `sampleLayers`、
     * 以及它们各自的调用点），任何一条自己另算一次就会出现「一处用 3840、一处用 800」的漂移。
     * 播放期用账本（与时钟同源），非播放期按当前样式+边实时算。
     */
    private fun edgeMsFor(e: TransitionEdge): Long =
        if (playbackEdgeMs > 0L) playbackEdgeMs
        else AodSceneCatalog.durationOf(styleId, e, homeSettings())

    private fun sampleLayers() {
        when {
            scrubP >= 0f -> SystemSceneMotion.sampleTimeline(scrubP, layers)
            edge != null -> SystemSceneMotion.sample(edge!!, t, layers, edgeMs = edgeMsFor(edge!!))
            else -> SystemSceneMotion.sampleStatic(scene, layers)
        }
        applyLockExitElapsed()
        applyFullAodAlpha()
        fillSnapshot()
    }

    /** 把本帧样式/时间轴/分层真值装配进快照；预览与真机渲染都只读这一份。 */
    private fun fillSnapshot() {
        val e = if (scrubP >= 0f) scrubEdge else edge
        val p = if (scrubP >= 0f) scrubT else t
        StageSnapshotEvaluator.fillWorld(
            snapshot, style.id, scene, e, p, layers,
            contentAlpha = layers.aodAlpha,
            wallpaperScale = wallpaperZoom(),
        )
        StageSnapshotEvaluator.fillWorldState(snapshot, allowAodDynamic, lensTransitionAngle, aodMotion.colorMix)
    }

    /**
     * 播放期内容退场按边起点绝对 elapsed：与整条边时长解耦，系统泵压快也不出台阶。
     *
     * 只覆盖锁屏↔桌面两条边的退场侧（锁屏解锁退锁屏、上滑回锁退桌面），
     * 进场侧与拖动、静止态仍走 t 口径。
     */
    private fun applyLockExitElapsed() {
        if (scrubP >= 0f || playbackStartMs <= 0L) return
        val e = edge ?: return
        if (e != TransitionEdge.LOCK_TO_HOME && e != TransitionEdge.HOME_TO_LOCK) return
        val eased = SystemSceneMotion.lockExitEased(SystemClock.uptimeMillis() - playbackStartMs)
        if (lockExitGeneration != playbackStartMs) {
            lockExitGeneration = playbackStartMs
            lockExitLastEased = -1f
        }
        if (eased < lockExitLastEased) return
        lockExitLastEased = eased
        if (e == TransitionEdge.LOCK_TO_HOME) {
            layers.lockAlpha = 1f - eased
            layers.lockScale = SystemSceneMotion.lockExitScale(
                SystemSceneMotion.LOCK_SCALE_PANORAMIC_FROM,
                SystemSceneMotion.LOCK_SCALE_PANORAMIC_TO,
                eased,
            )
        } else {
            layers.homeAlpha = 1f - eased
            layers.homeScale = SystemSceneMotion.lockExitScale(1f, SystemSceneMotion.HOME_SCALE_IN, eased)
        }
    }

    /** 全景息屏的整屏透明度走它自己的时长与曲线，不借系统转场时长。 */
    private fun applyFullAodAlpha() {
        if (style.form != AodForm.FULL) return
        val scrubbing = scrubP >= 0f
        val e = if (scrubbing) scrubEdge else edge
        if (e == null) return
        val p = if (scrubbing) scrubT else t
        FullAodMotion.sample(e, p, fullAodOut, direct = scrubbing)
        layers.aodAlpha = fullAodOut[0].coerceIn(0f, 1f)
    }

    private fun drawBitmapCover(
        canvas: Canvas,
        bitmap: Bitmap,
        w: Float,
        h: Float,
        zoom: Float,
        dx: Float,
        dy: Float,
        alpha: Float = 1f,
    ) {
        val box = BackdropFit.coverRect(w, h, bitmap.width, bitmap.height, zoom) ?: return
        src.set(0, 0, bitmap.width, bitmap.height)
        dst.set(box[0] + dx, box[1] + dy, box[2] + dx, box[3] + dy)
        iconPaint.shader = null
        iconPaint.colorFilter = null
        iconPaint.alpha = EffectOverlayPolicy.alphaByte(alpha)
        canvas.drawBitmap(bitmap, src, dst, iconPaint)
        iconPaint.alpha = 255
    }

    private fun drawSceneSky(canvas: Canvas, w: Float, h: Float, u: Float) {
        fill.style = Paint.Style.FILL
        fill.shader = linearOf(SceneSkyMath.skyGradient(w, h, u))
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        for (g in SceneSkyMath.skyGlows(w, h)) radialOf(canvas, g)
    }

    private fun drawMilkyWay(canvas: Canvas, w: Float, h: Float) {
        val save = canvas.save()
        canvas.rotate(
            SceneSkyMath.MILKYWAY_ANGLE_DEG,
            w * SceneSkyMath.MILKYWAY_PIVOT_X,
            h * SceneSkyMath.MILKYWAY_PIVOT_Y,
        )
        fill.style = Paint.Style.FILL
        fill.shader = linearOf(SceneSkyMath.milkyWayGradient(w, h, sceneSample.light))
        canvas.drawRect(
            w * SceneSkyMath.MILKYWAY_LEFT, h * SceneSkyMath.MILKYWAY_TOP,
            w * SceneSkyMath.MILKYWAY_RIGHT, h * SceneSkyMath.MILKYWAY_BOTTOM, fill,
        )
        fill.shader = null
        canvas.restoreToCount(save)
    }

    private fun drawSceneStars(canvas: Canvas, w: Float, h: Float) {
        SceneSkyMath.stars(
            stars, w, h, sceneSample.light,
            sceneSample.cameraX, sceneSample.cameraY, sceneSample.cameraScale,
            density * uiScale, starDots,
        )
        fill.style = Paint.Style.FILL
        fill.shader = null
        for (d in starDots) {
            fill.color = d.argb
            canvas.drawCircle(d.cx, d.cy, d.radius, fill)
        }
    }

    private fun drawClouds(canvas: Canvas, w: Float, h: Float, strength: Float, layer: Int) {
        SceneSkyMath.clouds(
            cloudBlobs, w, h, strength, layer,
            sceneSample.cameraX, sceneSample.cameraY, cloudSpecs,
        )
        for (c in cloudSpecs) {
            val save = canvas.save()
            canvas.translate(c.cx, c.cy)
            canvas.scale(1f, c.yScale)
            fill.style = Paint.Style.FILL
            fill.shader = radialOf(c.rx, c.stops)
            canvas.drawCircle(0f, 0f, c.rx, fill)
            fill.shader = null
            canvas.restoreToCount(save)
        }
    }

    private fun drawMountains(canvas: Canvas, w: Float, h: Float, u: Float) {
        val drift = SceneSkyMath.ridgeDrift(h, sceneSample.cameraY)
        buildRidge(SceneSkyMath.ridgePath(backRidge, w, h, drift))
        fill.style = Paint.Style.FILL
        fill.shader = linearOf(SceneSkyMath.ridgeBackGradient(w, h, u, drift))
        canvas.drawPath(path, fill)
        fill.shader = null

        buildRidge(SceneSkyMath.ridgePath(frontRidge, w, h, drift))
        fill.style = Paint.Style.FILL
        fill.shader = linearOf(SceneSkyMath.ridgeFrontGradient(w, h, u, drift))
        canvas.drawPath(path, fill)
        fill.shader = null
    }

    private fun buildRidge(r: RidgePath) {
        path.reset()
        path.moveTo(r.startX, r.startY)
        path.lineTo(r.firstX, r.firstY)
        for (c in r.cubics) path.cubicTo(c.c1x, c.c1y, c.c2x, c.c2y, c.x, c.y)
        path.lineTo(r.endX, r.endY)
        path.close()
    }

    private fun linearOf(s: LinearSpec): LinearGradient = LinearGradient(
        s.x0, s.y0, s.x1, s.y1,
        IntArray(s.stops.size) { s.stops[it].argb },
        FloatArray(s.stops.size) { s.stops[it].position },
        Shader.TileMode.CLAMP,
    )

    private fun radialOf(radius: Float, stops: List<GradientStop>): RadialGradient = RadialGradient(
        0f, 0f, radius,
        IntArray(stops.size) { stops[it].argb },
        FloatArray(stops.size) { stops[it].position },
        Shader.TileMode.CLAMP,
    )

    private fun radialShaderOf(s: RadialSpec): RadialGradient = if (s.stops.size == 2) {
        RadialGradient(s.cx, s.cy, s.radius, s.stops[0].argb, s.stops[1].argb, Shader.TileMode.CLAMP)
    } else {
        RadialGradient(
            s.cx, s.cy, s.radius,
            IntArray(s.stops.size) { s.stops[it].argb },
            FloatArray(s.stops.size) { s.stops[it].position },
            Shader.TileMode.CLAMP,
        )
    }

    private fun radialOf(canvas: Canvas, s: RadialSpec) {
        fill.style = Paint.Style.FILL
        fill.shader = radialShaderOf(s)
        canvas.drawCircle(s.cx, s.cy, s.radius, fill)
        fill.shader = null
    }

    private fun drawSceneMoon(canvas: Canvas, w: Float, h: Float, pose: ElementPose) {
        val radius = SceneSkyMath.moonRadius(w, pose.scale)
        val cx = pose.x * w
        val cy = pose.y * h

        for (g in SceneSkyMath.moonGlows(cx, cy, radius)) radialOf(canvas, g)

        fill.style = Paint.Style.FILL
        fill.shader = radialShaderOf(SceneSkyMath.moonBody(cx, cy, radius))
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null

        path.reset()
        path.addCircle(cx, cy, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(path)

        for (g in SceneSkyMath.moonSeas(cx, cy, radius)) radialOf(canvas, g)

        SceneSkyMath.moonCraters(moonMarks, cx, cy, radius, moonCraterSpecs)
        for (g in moonCraterSpecs) radialOf(canvas, g)

        radialOf(canvas, SceneSkyMath.moonSpecular(cx, cy, radius))

        fill.shader = linearOf(SceneSkyMath.moonTerminator(cx, cy, radius))
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null

        fill.shader = radialShaderOf(SceneSkyMath.moonNightSide(cx, cy, radius))
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null
        canvas.restoreToCount(save)

        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = dp(SceneSkyMath.MOON_STROKE_DP)
        stroke.shader = linearOf(SceneSkyMath.moonRimGradient(cx, cy, radius))
        canvas.drawCircle(cx, cy, radius - dp(SceneSkyMath.MOON_STROKE_INSET_DP), stroke)
        stroke.shader = null

        path.reset()
        path.addOval(
            r(
                cx + radius * SceneSkyMath.MOON_VEIL_LEFT, cy + radius * SceneSkyMath.MOON_VEIL_TOP,
                cx + radius * SceneSkyMath.MOON_VEIL_RIGHT, cy + radius * SceneSkyMath.MOON_VEIL_BOTTOM,
            ),
            Path.Direction.CW,
        )
        val veil = canvas.save()
        canvas.clipPath(path)
        radialOf(canvas, SceneSkyMath.moonVeil(cx, cy, radius))
        canvas.restoreToCount(veil)
    }

    private fun drawSceneHomeIcons(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255f).toInt())
        } else {
            canvas.save()
        }
        val scale = 0.97f + 0.03f * alpha.coerceIn(0f, 1f)
        canvas.scale(scale, scale, w / 2f, h * 0.52f)
        val geo = homeGeometry(w, h)
        val pose = homeStaggerPose(h)
        logHomeStagger(pose)
        drawAppGrid(canvas, geo, iconEntranceElapsedMs(), pose.first, pose.second)
        drawHomeDots(canvas, geo, pose.first, pose.second)
        canvas.restoreToCount(layer)
    }

    private fun drawSceneHomeDock(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255f).toInt())
        } else {
            canvas.save()
        }
        val pose = homeStaggerPose(h)
        drawDock(canvas, homeGeometry(w, h), pose.first, pose.second)
        canvas.restoreToCount(layer)
    }

    /**
     * 桌面层错峰可见度与位移：整层同相位，取末槽（退场零延迟、入场最后落位）。
     *
     * 窗口从中心收缩，外围元素本来就更晚被裁；按元素序号给延迟会让外围元素
     * 在轮到自己之前就被窗口吃掉（零位移消失）。取末槽保证退场一开始就位移。
     */
    private fun homeStaggerPose(h: Float): Pair<Float, Float> {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (effEdge == null) return 1f to 0f
        val effT = if (scrubP >= 0f) scrubT else t
        val entering = effEdge.to == SceneState.HOME
        val windowP = if (sceneSpec?.lens == true) SailLensMotion.contentWindowProgress(effEdge, effT) else null
        val layerProgress = windowP ?: if (entering) layers.homeAlpha else 1f - layers.homeAlpha
        val travel = if (entering || !windowClipped) HOME_STAGGER_TRAVEL else HOME_STAGGER_EXIT_TRAVEL
        SystemSceneMotion.contentStagger(
            layerProgress, SystemSceneMotion.CONTENT_STAGGER_COUNT - 1, entering, travel, homePose,
            direct = scrubP >= 0f,
        )
        val visible = if (entering) homePose.progress else 1f - homePose.progress
        return visible to homePose.shift * h
    }

    private val homePose = SystemSceneMotion.ContentPose()

    private var homeStaggerLogKey: String? = null
    private var homeStaggerLogAt = 0L

    /** 桌面层错峰诊断：可见度与像素位移，节流按量化档位。 */
    private fun logHomeStagger(pose: Pair<Float, Float>) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (effEdge == null) return
        val now = SystemClock.uptimeMillis()
        val key = "${effEdge.name}|${(pose.first * 20f).toInt()}"
        if (key == homeStaggerLogKey && now - homeStaggerLogAt < 800L) return
        homeStaggerLogKey = key
        homeStaggerLogAt = now
        Lg.i(
            TAG,
            "home-stagger edge=${effEdge.name} clipped=$windowClipped" +
                " v=${"%.3f".format(pose.first)} dy=${"%.1f".format(pose.second)}",
        )
    }

    /** 镜片款息屏时钟淡入淡出系数：与息屏层同窗同曲线，只作用息屏段，其它态恒 1。 */
    private fun lensClockFade(): Float {
        if (sceneSpec?.lens != true) return 1f
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (effEdge == null) return 1f
        val effT = if (scrubP >= 0f) scrubT else t
        SailLensMotion.fade(effEdge, effT, sailFade)
        val aodWeight = AodClockEntry.weightOf(effEdge, effT, scene)
        val a = AodClockVisibility.lensFactor(sailFade.aodClockAlpha, aodWeight)
        logClockFade(effEdge, effT, a)
        return a
    }

    /** 隐藏息屏时钟的可见度系数：只有息屏端吃它，编辑态恒 1 以便拖柄仍可操作。 */
    private fun aodClockFactor(aodWeight: Float): Float =
        if (driftFrozen()) 1f else AodClockVisibility.factor(aodClockHidden, aodWeight)

    private var clockFadeLogKey: String? = null
    private var clockFadeLogAt = 0L

    private fun logClockFade(edge: TransitionEdge?, t: Float, alpha: Float) {
        val now = SystemClock.uptimeMillis()
        val key = "${edge?.name}|${(alpha * 20f).toInt()}"
        if (key == clockFadeLogKey && now - clockFadeLogAt < 800L) return
        clockFadeLogKey = key
        clockFadeLogAt = now
        Lg.i(TAG, "lens-clockfade edge=${edge?.name} t=${"%.3f".format(t)} a=${"%.3f".format(alpha)}")
    }

    /** 锁屏↔桌面整屏轻模糊转清晰：画在锐利底图之后、压暗层之前，两者被同等压暗。 */
    private fun drawBlurClearLayer(canvas: Canvas, w: Float, h: Float, effEdge: TransitionEdge?, effT: Float) {
        val a = SailLensMotion.wallpaperBlur(
            effEdge, effT, SailLensMotion.blurClearAlpha(effEdge, effT),
        )
        if (a <= 0.002f) return
        lensRenderer.drawSoftBackdrop(canvas, w, h, a, wallpaperZoom())
        logBlurClear(effEdge, effT, a)
    }

    private var blurClearLogKey: String? = null
    private var blurClearLogAt = 0L

    private fun logBlurClear(edge: TransitionEdge?, t: Float, alpha: Float) {
        val now = SystemClock.uptimeMillis()
        val key = "${edge?.name}|${(alpha * 20f).toInt()}"
        if (key == blurClearLogKey && now - blurClearLogAt < 800L) return
        blurClearLogKey = key
        blurClearLogAt = now
        Lg.i(
            TAG,
            "lens-blurclear edge=${edge?.name} t=${"%.3f".format(t)} a=${"%.3f".format(alpha)} " +
                "zoom=${"%.3f".format(wallpaperZoom())}",
        )
    }

    /** 全场景只画一颗时钟，位置/缩放/透明度/旋转由时钟状态机逐帧插值；布局配置的偏移随插值一起过渡。 */
    /**
     * 预览用场景胶囊样例。
     *
     * 真机内容来自 SystemUI 的流体云实时活动，App 进程取不到；这里用带「示例」字样的占位内容，
     * 让排版与真机同源，同时不冒充真实事件。只在静止息屏态出现，与真机 surface==AOD 同口径。
     */
    private fun previewSceneCapsule(): AodSceneCapsule? {
        if (!aodSceneInfo || scene != SceneState.AOD || effEdgeNow() != null) return null
        return AodSceneCapsule(
            title = context.getString(R.string.settings_aod_scene_preview_title),
            subtitle = context.getString(R.string.settings_aod_scene_preview_subtitle),
        )
    }

    private fun drawSceneClock(canvas: Canvas, w: Float, h: Float) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        val aodWeight = AodClockEntry.weightOf(effEdge, effT, scene)
        val visible = aodClockFactor(aodWeight)
        val staticAod = effEdge == null && scene == SceneState.AOD
        val infoPercent = if (staticAod) batteryPercent() else null
        val infoEnabled = staticAod && aodInfoBattery
        if (sceneSpec == null && edge == null && scrubP < 0f && clockTailEdge == null &&
            visible > 0.002f &&
            editDelegate.drawClockOverride(
                canvas, w, h, timeText, dateText, sceneClockColor(),
                infoBatteryPercent = infoPercent, infoBatteryEnabled = infoEnabled,
                sceneCapsule = previewSceneCapsule(),
            )
        ) return
        // 时钟姿态先写进快照，绘制只读快照字段（与真机幕布同一份契约）
        StageSnapshotEvaluator.fillClock(snapshot, clockMachine.pose)
        val pose = snapshot.clock
        val a = (pose.alpha * lensClockFade() * visible).coerceIn(0f, 1f)
        if (a <= 0.002f) return
        // 漂移按息屏权重渐变：只在静止 AOD 给全量会让边首尾各跳一次
        val drift = if (driftFrozen()) {
            0f
        } else {
            AodDrift.offsetY(SystemClock.uptimeMillis()) * aodWeight
        }
        val off = editDelegate.clockOffset(effEdge, effT, scrubP >= 0f)
        val elemOff = elementOffsetAt(ElementLayout.CLOCK, effEdge, effT)
        val entry = AodClockEntry.blend(clockEntryScale(), editDelegate.aodWeight(effEdge, effT))
        val clockScale = pose.scale * entry
        val portraitTopLeft = sceneSpec?.portrait == true && effEdge == null && scene == SceneState.AOD
        val cx: Float
        val cy: Float
        if (portraitTopLeft) {
            val measured = ClockGlyphPainter.measureTime(
                text, ClockLayout.fontPx(w, h, clockScale), timeText,
                deviceClock, -0.018f,
            )
            val center = PortraitSource.clockCenterPx(density * uiScale, measured[0], measured[1])
            // 人像款走官方位，但元素偏移与 hook 一样照样叠加（否则布局页拖了没反应）
            cx = center[0] + elemOff.dx * w
            cy = center[1] + elemOff.dy * h
        } else {
            cx = (pose.centerX + off.first + elemOff.dx) * w
            cy = (pose.centerY + off.second + elemOff.dy + drift) * h
        }
        val handPaintFace = (sceneSpec?.handPaintStyle ?: 0) > 0 &&
            (scene == SceneState.AOD || effEdge?.from == SceneState.AOD || effEdge?.to == SceneState.AOD)
        val tookOver = editDelegate.drawSceneClockAt(
            canvas, w, h, cx, cy, a, pose.rotationDeg, effEdge, effT, timeText, dateText,
            clockScale, sceneClockColor(), scrubP >= 0f, infoPercent, infoEnabled,
            sceneCapsule = previewSceneCapsule(), handPaint = handPaintFace,
        )
        logClockScale(tookOver, pose.scale, entry, clockScale, effEdge, effT)
        if (tookOver) return
        val layer = if (a < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (a * 255f).toInt())
        } else {
            -1
        }
        val rotated = if (pose.rotationDeg != 0f) {
            canvas.save().also { canvas.rotate(pose.rotationDeg, cx, cy) }
        } else {
            -1
        }
        drawClockBlock(
            canvas, cx, cy, ClockLayout.fontPx(w, h, clockScale), sceneClockColor(), 0.62f,
            if (handPaintFace) ClockTypefaces.handPaint(context) else deviceClock,
            handPaintFace,
        )
        if (rotated >= 0) canvas.restoreToCount(rotated)
        if (layer >= 0) canvas.restoreToCount(layer)
    }

    /** 时钟字号链路诊断：节流打印接管方与三个乘子，定位跨态字号跳变。 */
    private fun logClockScale(tookOver: Boolean, poseScale: Float, entry: Float, final: Float, edge: TransitionEdge?, t: Float) {
        val now = SystemClock.uptimeMillis()
        val key = "$tookOver|${(final * 200f).toInt()}|${edge?.name}|${(t * 20f).toInt()}"
        if (key == clockScaleLogKey && now - clockScaleLogAt < 1500L) return
        clockScaleLogKey = key
        clockScaleLogAt = now
        Lg.i(TAG, "clock-scale delegate=$tookOver pose=$poseScale entry=$entry final=$final edge=$edge t=$t scene=$scene scrub=$scrubP")
    }

    private var clockScaleLogKey = ""
    private var clockScaleLogAt = 0L

    private fun sceneClockColor(): Int = when {
        scrubP >= 0f -> if (scrubP <= 0.5f) {
            lerpColor(ClockLayout.AOD_CLOCK_COLOR, LOCK_CLOCK_COLOR, scrubP / 0.5f)
        } else {
            lerpColor(LOCK_CLOCK_COLOR, HOME_CLOCK_COLOR, (scrubP - 0.5f) / 0.5f)
        }

        edge != null -> lerpColor(
            clockColorOf(edge!!.from),
            clockColorOf(edge!!.to),
            SystemSceneMotion.clockCurve(edge!!).map(t),
        )

        else -> clockColorOf(scene)
    }

    private fun clockColorOf(state: SceneState): Int = when (state) {
        SceneState.AOD -> ClockLayout.AOD_CLOCK_COLOR
        SceneState.LOCK -> LOCK_CLOCK_COLOR
        SceneState.HOME -> HOME_CLOCK_COLOR
    }

    // ---------------------------------------------------------------- 通用部件

    private fun drawClockBlock(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        base: Float,
        timeColor: Int,
        dateAlpha: Float,
        timeTypeface: Typeface = deviceClock,
        handPaint: Boolean = false,
    ) {
        text.typeface = timeTypeface
        text.textSize = base
        // 官方 TimeView 无字距属性；手绘款按官方版式取 0。
        text.letterSpacing = if (handPaint) 0f else -0.018f
        text.textAlign = Paint.Align.CENTER
        text.color = timeColor
        text.alpha = 255
        val fm = text.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        if (handPaint) text.shader = handPaintGradient(timeText, cx, baseline, text) else text.shader = null
        canvas.drawText(timeText, cx, baseline, text)

        text.typeface = if (handPaint) ClockTypefaces.date() else sansMedium
        text.textSize = base * if (handPaint) HandPaintLayout.DATE_FONT_RATIO else 0.132f
        // 官方 DateView 无字距属性；手绘款取 0，与 hook 侧同源。
        text.letterSpacing = if (handPaint) 0f else 0.10f
        text.color = EditChromePainter.DATE_COLOR
        text.alpha = (dateAlpha.coerceIn(0f, 1f) * 255f).toInt()
        val dateCy = cy + base * (if (handPaint) HandPaintLayout.DATE_CENTER_DELTA else 0.64f)
        val dfm = text.fontMetrics
        val dateBaseline = dateCy - (dfm.ascent + dfm.descent) / 2f
        if (handPaint) text.shader = handPaintGradient(dateText, cx, dateBaseline, text) else text.shader = null
        canvas.drawText(dateText, cx, dateBaseline, text)
        text.shader = null
        text.alpha = 255
    }

    /** 手绘款预览字色：按该行外接框左上→右下铺黄绿→青绿，与 hook 侧同一组色。 */
    private fun handPaintGradient(face: String, cx: Float, baseline: Float, paint: Paint): Shader {
        val fm = paint.fontMetrics
        val half = paint.measureText(face).coerceAtLeast(1f) / 2f
        return LinearGradient(
            cx - half, baseline + fm.ascent,
            cx + half, baseline + fm.descent,
            HandPaintLayout.GRADIENT_START, HandPaintLayout.GRADIENT_END, Shader.TileMode.CLAMP,
        )
    }

    /** 锁屏浮层逐元素错峰：天气行 index0、通知卡 index1，位移与透明度各自独立。 */
    private val lockPose = SystemSceneMotion.ContentPose()

    /**
     * 元素可见度与位移：退场时 progress 是「已让位程度」，可见度取 1-progress。
     *
     * 有窗口裁切的样式退场走大行程，让内容在仍可见时就滑出窗口，而不是淡没后才被裁。
     */
    private fun lockElementPose(index: Int, h: Float): Pair<Float, Float> {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (effEdge == null) return 1f to 0f
        val effT = if (scrubP >= 0f) scrubT else t
        val entering = effEdge.to == SceneState.LOCK
        val windowP = if (sceneSpec?.lens == true) SailLensMotion.contentWindowProgress(effEdge, effT) else null
        val layerProgress = windowP ?: if (entering) layers.lockAlpha else 1f - layers.lockAlpha
        val travel = lockExitTravel(entering, index)
        SystemSceneMotion.contentStagger(
            layerProgress, index, entering, travel, lockPose, direct = scrubP >= 0f,
        )
        val visible = if (entering) lockPose.progress else 1f - lockPose.progress
        return visible to lockPose.shift * h
    }

    /** 当前样式是否靠窗口裁切承担进出场（镜片圆窗 / 照片方窗）。 */
    private var windowClipped = false

    /**
     * 按窗口形状与元素选退场行程：方窗收拢慢需更大让位，通知卡底沿更低需再大一档。
     *
     * 解锁边窗口恒覆盖全屏、不裁切内容，大行程只会把内容甩出屏顶，故走小行程。
     */
    private fun lockExitTravel(entering: Boolean, index: Int): Float {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (entering || !windowClipped) return LOCK_STAGGER_TRAVEL
        if (effEdge == TransitionEdge.LOCK_TO_HOME) return LOCK_STAGGER_TRAVEL
        val square = contentWindow.shape == ContentWindow.Shape.SQUARE
        return when (index) {
            LOCK_CARD_INDEX -> if (square) LOCK_STAGGER_EXIT_TRAVEL_CARD_SQUARE else LOCK_STAGGER_EXIT_TRAVEL_CARD
            else -> if (square) LOCK_STAGGER_EXIT_TRAVEL_SQUARE else LOCK_STAGGER_EXIT_TRAVEL
        }
    }

    /**
     * 锁屏层（天气行 + 通知卡）。
     *
     * [frozen] = 画静态目标态：跳过逐元素错峰，按满可见度、零位移画。
     * 揭开快照必须用它 —— 快照是「目标态整屏画面」，带转场进度画会把当前姿态烤进位图，
     * 而位图按目标态缓存（键里没有 edge/t），整条边都会沿用那一帧的姿态。
     */
    private fun drawLockOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        alpha: Float,
        shift: Float = 0f,
        frozen: Boolean = false,
    ) {
        val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (alpha.coerceIn(0f, 1f) * 255f).toInt())
        if (shift != 0f) canvas.translate(0f, shift)

        val weatherPose = if (frozen) 1f to 0f else lockElementPose(LOCK_WEATHER_INDEX, h)
        val cardPose = if (frozen) 1f to 0f else lockElementPose(LOCK_CARD_INDEX, h)
        if (!frozen) logLockStagger(weatherPose, cardPose)
        drawLockWeather(canvas, w, h, weatherPose.first, weatherPose.second)
        drawLockCard(canvas, w, h, cardPose.first, cardPose.second)
        val widgetAlpha = if (frozen) 1f else cardPose.first.coerceIn(0f, 1f)
        if (widgetAlpha > 0.002f) {
            val widgetLayer = if (widgetAlpha < 0.999f) {
                canvas.saveLayerAlpha(0f, 0f, w, h, (widgetAlpha * 255f).toInt())
            } else {
                canvas.save()
            }
            if (!frozen && cardPose.second != 0f) canvas.translate(0f, cardPose.second)
            editDelegate.drawContent(canvas, w, h, SceneState.LOCK)
            canvas.restoreToCount(widgetLayer)
        }

        canvas.restoreToCount(layer)
    }

    private var lockStaggerLogKey: String? = null
    private var lockStaggerLogAt = 0L
    private var previewFrameLogAt = 0L
    private var sceneWorldLogKey: String? = null
    private var sceneWorldLogAt = 0L

    /**
     * 世界层取心诊断：内容锚点与样式时钟锚点同帧输出。
     *
     * 挪动或拉伸时钟后 `clockAod` 变而 `lens/photo` 必须不变，用于核对内容与时钟独立。
     */
    private fun logSceneWorld(spec: AodSceneSpec) {
        val now = SystemClock.uptimeMillis()
        val anchor = spec.contentAnchor
        val key = "${spec.contract.id}|${anchor?.centerX}|${anchor?.centerY}|${scene}"
        if (key == sceneWorldLogKey && now - sceneWorldLogAt < 1000L) return
        sceneWorldLogKey = key
        sceneWorldLogAt = now
        val lens = WorldCenterPolicy.lensCenter(anchor)
        val photo = WorldCenterPolicy.photoCenter(anchor)
        val clock = spec.clockAnchors[SceneState.AOD]
        Lg.i(
            TAG,
            "scene-world style=${spec.contract.id} state=$scene" +
                " lens=${"%.3f,%.3f".format(lens.first, lens.second)}" +
                " photo=${"%.3f,%.3f".format(photo.first, photo.second)}" +
                " anchor=${anchor?.let { "%.3f,%.3f".format(it.centerX, it.centerY) } ?: "none"}" +
                " clockAod=${clock?.let { "%.3f,%.3f".format(it.centerX, it.centerY) } ?: "none"}",
        )
    }

    /**
     * 预览侧逐帧通道：与 hook 的 `stage-frame-fast` 对应，供不需要 SystemUI 的 E2 取证。
     *
     * 边内 120ms、静止 800ms；静止态不打（只在播放/拖动时输出）。
     * `p` 是当前边的局部进度（拖动时取 `localT`），层量全部取自本帧 `layers`。
     */
    private fun logPreviewFrame(mask: Boolean? = null) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (effEdge == null) return
        val now = SystemClock.uptimeMillis()
        val inEdge = scrubP < 0f && t < 1f
        if (now - previewFrameLogAt < (if (inEdge) PREVIEW_FRAME_IN_EDGE_MS else PREVIEW_FRAME_IDLE_MS)) return
        previewFrameLogAt = now
        val p = if (scrubP >= 0f) scrubT else t
        val iconMs = iconEntranceElapsedMs()
        val icon = if (iconMs >= 0L) {
            // 日志与绘制各用一份姿态实例：绘制在分流之后，日志若读共享实例会落后一帧
            HomeMotion.iconEntrance(homeIconEffect, iconMs, iconDurationMs(), homeIconTravelPercent, iconLogPose)
            " ie=$iconMs is=${"%.3f".format(iconLogPose.scale)} ia=${"%.3f".format(iconLogPose.alpha)}" +
                " ir=${"%.1f".format(iconLogPose.rotationDeg)}"
        } else {
            ""
        }
        Lg.i(
            TAG,
            "preview-frame: edge=${effEdge.name} mode=${if (scrubP >= 0f) "scrub" else "play"}" +
                " p=${"%.3f".format(p)} lk=${"%.3f".format(layers.lockAlpha)}" +
                " aod=${"%.3f".format(layers.aodAlpha)} home=${"%.3f".format(layers.homeAlpha)}" +
                " dim=${"%.3f".format(layers.dim)} wp=${"%.3f".format(wallpaperZoom())}" +
                " ls=${"%.4f".format(layers.lockScale)}" +
                " rect=${"%.0f,%.0f,%.0f,%.0f".format(phoneRect.left, phoneRect.top, phoneRect.right, phoneRect.bottom)}" +
                " srcDraw=${"%.3f".format(stateAlpha(effEdge.from, effEdge, true))}" +
                " dstDraw=${"%.3f".format(stateAlpha(effEdge.to, effEdge, false))}" +
                icon +
                (mask?.let { " mask=$it" } ?: ""),
        )
    }

    /** 逐元素错峰诊断：两元素可见度与像素位移，节流按量化档位。 */
    private fun logLockStagger(weather: Pair<Float, Float>, card: Pair<Float, Float>) {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        if (effEdge == null) return
        val now = SystemClock.uptimeMillis()
        val key = "${effEdge.name}|${(weather.first * 20f).toInt()}|${(card.first * 20f).toInt()}"
        if (key == lockStaggerLogKey && now - lockStaggerLogAt < 800L) return
        lockStaggerLogKey = key
        lockStaggerLogAt = now
        Lg.i(
            TAG,
            "lock-stagger edge=${effEdge.name} clipped=$windowClipped" +
                " shape=${contentWindow.shape}" +
                " travel=${"%.2f".format(lockExitTravel(effEdge.to == SceneState.LOCK, LOCK_WEATHER_INDEX))}" +
                " cardTravel=${"%.2f".format(lockExitTravel(effEdge.to == SceneState.LOCK, LOCK_CARD_INDEX))}" +
                " weather=${"%.3f".format(weather.first)}/${"%.1f".format(weather.second)}" +
                " card=${"%.3f".format(card.first)}/${"%.1f".format(card.second)}",
        )
    }

    /** 天气行：太阳图标 + 温度 + 城市，按自身错峰可见度与位移绘制。 */
    private fun drawLockWeather(canvas: Canvas, w: Float, h: Float, visible: Float, shift: Float) {
        if (visible <= 0.002f) return
        val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (visible.coerceIn(0f, 1f) * 255f).toInt())
        if (shift != 0f) canvas.translate(0f, shift)
        val weatherY = h * 0.375f
        val glyphR = dp(9f)
        val glyphX = dp(24f) + glyphR
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = 0xFFFFD479.toInt()
        canvas.drawCircle(glyphX, weatherY - dp(1f), glyphR, fill)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = dp(1.2f)
        stroke.shader = null
        stroke.pathEffect = null
        stroke.color = alphaColor(0xFFFFD479.toInt(), 0.55f)
        var ray = 0
        while (ray < 8) {
            val angle = Math.toRadians((ray * 45).toDouble())
            val ix = glyphX + (glyphR + dp(2.5f)) * Math.cos(angle).toFloat()
            val iy = weatherY - dp(1f) + (glyphR + dp(2.5f)) * Math.sin(angle).toFloat()
            val ox = glyphX + (glyphR + dp(5f)) * Math.cos(angle).toFloat()
            val oy = weatherY - dp(1f) + (glyphR + dp(5f)) * Math.sin(angle).toFloat()
            canvas.drawLine(ix, iy, ox, oy, stroke)
            ray++
        }

        text.typeface = sansMedium
        text.textSize = sp(14f)
        text.letterSpacing = 0.02f
        text.textAlign = Paint.Align.LEFT
        text.color = 0xFFF2F6FA.toInt()
        canvas.drawText("晴 13°", glyphX + glyphR + dp(28f), weatherY + dp(5f), text)

        text.typeface = sans
        text.textSize = sp(12f)
        text.letterSpacing = 0.04f
        text.textAlign = Paint.Align.RIGHT
        text.color = 0x9FE8EEF5.toInt()
        canvas.drawText("北京市", w - dp(24f), weatherY + dp(5f), text)
        text.textAlign = Paint.Align.LEFT
        canvas.restoreToCount(layer)
    }

    /** 通知卡：按自身错峰可见度与位移绘制，与天气行不同相。 */
    private fun drawLockCard(canvas: Canvas, w: Float, h: Float, visible: Float, shift: Float) {
        if (visible <= 0.002f) return
        val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (visible.coerceIn(0f, 1f) * 255f).toInt())
        if (shift != 0f) canvas.translate(0f, shift)
        drawNotificationCard(canvas, w, h * 0.415f, 0)
        canvas.restoreToCount(layer)
    }

    private fun drawNotificationCard(canvas: Canvas, w: Float, h: Float, index: Int) {
        val cardH = dp(64f)
        val left = dp(16f)
        val right = w - dp(16f)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = if (index == 0) 0x26FFFFFF else 0x1CFFFFFF
        canvas.drawRoundRect(r(left, h, right, h + cardH), dp(22f), dp(22f), fill)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = dp(1f)
        stroke.pathEffect = null
        stroke.color = if (index == 0) 0x2BFFFFFF else 0x1FFFFFFF
        canvas.drawRoundRect(r(left, h, right, h + cardH), dp(22f), dp(22f), stroke)

        val iconSize = dp(34f)
        val iconCx = left + dp(20f) + iconSize / 2f
        val iconCy = h + cardH / 2f
        drawAppIcon(canvas, index, iconCx, iconCy, iconSize)

        text.typeface = sansMedium
        text.textSize = sp(13f)
        text.letterSpacing = 0.02f
        text.textAlign = Paint.Align.LEFT
        text.color = 0xFFF4F7FA.toInt()
        val textX = iconCx + iconSize / 2f + dp(12f)
        val titleBaseline = h + dp(25f)
        canvas.drawText(homeIcons.getOrNull(index)?.label ?: previewApps[index].label, textX, titleBaseline, text)

        text.typeface = sans
        text.textSize = sp(11.5f)
        text.letterSpacing = 0f
        text.color = 0xB3E8EEF5.toInt()
        canvas.drawText(
            if (index == 0) "妈：记得按时吃饭" else "有 2 条新内容待查看",
            textX, titleBaseline + dp(17f), text,
        )

        text.typeface = sans
        text.textSize = sp(10.5f)
        text.textAlign = Paint.Align.RIGHT
        text.color = 0x80FFFFFF.toInt()
        canvas.drawText(if (index == 0) "现在" else "8 分钟前", right - dp(16f), titleBaseline - dp(2f), text)
        text.textAlign = Paint.Align.LEFT
    }

    /** 按预览缩放折算的等效密度：dp 常量乘它即得预览像素。 */
    private fun previewDensity(): Float = density * uiScale

    /** 桌面几何按尺寸缓存，尺寸不变不重算。 */
    private fun homeGeometry(w: Float, h: Float): HomeGeometry {
        val key = "$w|$h|$uiScale|$homePages"
        homeGeometry?.let { if (key == homeGeometryKey) return it }
        text.typeface = sansMedium
        text.textSize = HomeLayout.ICON_TEXT_SP * scaled * uiScale
        text.getFontMetrics(labelMetrics)
        val labelH = labelMetrics.descent - labelMetrics.ascent
        val geo = HomeGeometry.solve(w, h, previewDensity(), labelH, homePages)
        homeGeometry = geo
        homeGeometryKey = key
        return geo
    }

    private fun drawAppGrid(
        canvas: Canvas,
        geo: HomeGeometry,
        entranceMs: Long,
        visible: Float = 1f,
        shift: Float = 0f,
    ) {
        val count = min(previewApps.size, HomeLayout.COLUMNS * HomeLayout.ROWS)
        val w = geo.widthPx
        val h = geo.heightPx
        val alpha: Float
        if (entranceMs >= 0L) {
            HomeMotion.iconEntrance(homeIconEffect, entranceMs, iconDurationMs(), homeIconTravelPercent, iconPose)
            alpha = (iconPose.alpha * visible.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        } else {
            alpha = visible.coerceIn(0f, 1f)
        }
        if (alpha <= 0.002f) return
        val layer = if (alpha < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255f).toInt())
        } else {
            canvas.save()
        }
        if (entranceMs >= 0L) {
            canvas.rotate(iconPose.rotationDeg, w / 2f, h / 2f)
            canvas.scale(iconPose.scale, iconPose.scale, w / 2f, h / 2f)
        } else if (shift != 0f) {
            canvas.translate(0f, shift)
        }
        text.typeface = sansMedium
        text.textSize = HomeLayout.ICON_TEXT_SP * scaled * uiScale
        text.letterSpacing = 0f
        text.textAlign = Paint.Align.CENTER
        text.color = HomeLayout.labelColorFor(isBrightBackdrop())
        text.setShadowLayer(
            HomeLayout.LABEL_SHADOW_RADIUS_DP * geo.density, 0f, 0f, HomeLayout.LABEL_SHADOW_COLOR,
        )
        text.getFontMetrics(labelMetrics)
        for (index in 0 until count) {
            val labelX = geo.cellIconLeftPx(index) + geo.iconSizePx / 2f
            val labelY = geo.cellLabelTopPx(index) - labelMetrics.ascent
            val label = homeIcons.getOrNull(index)?.label ?: previewApps[index].label
            drawAppIcon(canvas, index, labelX, geo.cellIconTopPx(index) + geo.iconSizePx / 2f, geo.iconSizePx)
            canvas.drawText(label, labelX, labelY, text)
        }
        text.clearShadowLayer()
        canvas.restoreToCount(layer)
    }

    private fun iconEntranceElapsedMs(): Long {
        val effEdge = (if (scrubP >= 0f) scrubEdge else edge) ?: return -1L
        val entering = effEdge.to == SceneState.HOME
        if (!entering && effEdge.from != SceneState.HOME) return -1L
        val effT = if (scrubP >= 0f) scrubT else t
        val elapsed = effT.coerceIn(0f, 1f) * edgeMsFor(effEdge)
        val duration = iconDurationMs()
        val shownMs = if (entering) elapsed else duration - elapsed
        return kotlin.math.ceil(shownMs.coerceIn(0f, duration)).toLong()
    }

    private fun iconDurationMs(): Float {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        return if (effEdge == null) homeIconDurationMs else min(homeIconDurationMs, edgeMsFor(effEdge).toFloat())
    }

    private val iconPose = IconEntranceState()

    /** 日志专用姿态实例：避免读绘制实例时因调用次序拿到上一帧的值。 */
    private val iconLogPose = IconEntranceState()

    private fun drawAppIcon(canvas: Canvas, index: Int, cx: Float, cy: Float, size: Float) {
        val icon = homeIcons.getOrNull(index)
        val bitmap = icon?.bitmap ?: icon?.drawable?.let { cachedIconBitmap(index, it, size) }
        if (bitmap != null && !bitmap.isRecycled) {
            dst.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
            src.set(0, 0, bitmap.width, bitmap.height)
            iconPaint.alpha = 255
            canvas.drawBitmap(bitmap, src, dst, iconPaint)
            return
        }
        val radius = HomeLayout.iconCornerRadiusPx(size)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = 0x33FFFFFF
        canvas.drawRoundRect(r(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f), radius, radius, fill)
    }

    private fun cachedIconBitmap(index: Int, drawable: Drawable, size: Float): Bitmap {
        val px = size.toInt().coerceAtLeast(1)
        val slot = iconBitmapCache[index]
        if (slot != null && slot.first === drawable && slot.second.width == px && !slot.second.isRecycled) {
            return slot.second
        }
        val bitmap = HomeIconSource.toBitmap(drawable, px)
        iconBitmapCache[index] = drawable to bitmap
        return bitmap
    }

    private fun drawHomeWeather(canvas: Canvas, w: Float, h: Float) {
        text.typeface = sans
        text.textSize = sp(11f)
        text.letterSpacing = 0.03f
        text.textAlign = Paint.Align.CENTER
        text.color = 0x99FFFFFF.toInt()
        canvas.drawText("晴 13° · 北京市", w / 2f, h * 0.192f, text)
    }

    private fun drawHomeDots(canvas: Canvas, geo: HomeGeometry, visible: Float = 1f, shift: Float = 0f) {
        if (visible <= 0.002f) return
        val layer = canvas.saveLayerAlpha(
            0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(),
            (visible.coerceIn(0f, 1f) * 255f).toInt(),
        )
        if (shift != 0f) canvas.translate(0f, shift)
        fill.style = Paint.Style.FILL
        fill.shader = null
        val radius = geo.indicatorItemSizePx / 2f
        val cy = geo.indicatorItemTopPx() + radius
        for (i in 0 until homePages) {
            val alpha = if (i == 0) HomeLayout.INDICATOR_ACTIVE_ALPHA else HomeLayout.INDICATOR_NORMAL_ALPHA
            fill.color = Color.argb(alpha, 255, 255, 255)
            canvas.drawCircle(geo.indicatorItemLeftPx(i) + radius, cy, radius, fill)
        }
        canvas.restoreToCount(layer)
    }

    private fun drawDock(canvas: Canvas, geo: HomeGeometry, visible: Float = 1f, shift: Float = 0f) {
        if (visible <= 0.002f) return
        val layer = canvas.saveLayerAlpha(
            0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(),
            (visible.coerceIn(0f, 1f) * 255f).toInt(),
        )
        if (shift != 0f) canvas.translate(0f, shift)
        val left = geo.hotseatLeftPx
        val top = geo.hotseatTopPx
        val right = left + geo.hotseatWidthPx
        val bottom = top + geo.hotseatHeightPx
        val radius = geo.hotseatRadiusPx
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = HomeLayout.hotseatFillFor(isBrightBackdrop())
        canvas.drawRoundRect(r(left, top, right, bottom), radius, radius, fill)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = HomeLayout.HOTSEAT_STROKE_PX * uiScale
        stroke.pathEffect = null
        stroke.shader = null
        stroke.color = HomeLayout.HOTSEAT_STROKE_COLOR
        canvas.drawRoundRect(r(left, top, right, bottom), radius, radius, stroke)
        val iconTop = geo.hotseatIconTopPx()
        for (i in 0 until HomeLayout.HOTSEAT_ICONS) {
            val index = HomeIconSource.grid.size + i
            val iconLeft = geo.hotseatIconLeftPx(i)
            drawAppIcon(
                canvas, index,
                iconLeft + geo.hotseatIconSizePx / 2f,
                iconTop + geo.hotseatIconSizePx / 2f,
                geo.hotseatIconSizePx,
            )
        }
        canvas.restoreToCount(layer)
    }

    private fun drawBokeh(canvas: Canvas, w: Float, h: Float, strength: Float) {
        val spots = floatArrayOf(
            0.18f, 0.24f, 0.030f, 0.05f,
            0.32f, 0.16f, 0.018f, 0.04f,
            0.74f, 0.34f, 0.026f, 0.045f,
            0.86f, 0.62f, 0.020f, 0.035f,
            0.44f, 0.82f, 0.024f, 0.04f,
            0.10f, 0.66f, 0.016f, 0.03f,
        )
        var i = 0
        while (i < spots.size) {
            val cx = w * spots[i]
            val cy = h * spots[i + 1]
            val radius = w * spots[i + 2]
            val a = spots[i + 3] * strength
            radial(canvas, cx, cy, radius, alphaColor(0xFFFFFFFF.toInt(), a), 0x00FFFFFF)
            i += 4
        }
    }

    private fun drawAmbientWallpaper(canvas: Canvas, w: Float, h: Float) {
        fill.style = Paint.Style.FILL
        fill.shader = LinearGradient(
            0f, 0f, w * 0.32f, h,
            intArrayOf(0xFF101828.toInt(), 0xFF080C16.toInt(), 0xFF02040A.toInt()),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        radial(canvas, w * 0.24f, h * 0.30f, w * 0.68f, alphaColor(0xFF6E7FC6.toInt(), 0.20f), 0x006E7FC6)
        radial(canvas, w * 0.82f, h * 0.20f, w * 0.62f, alphaColor(0xFF3E6FD1.toInt(), 0.18f), 0x003E6FD1)
        radial(canvas, w * 0.64f, h * 0.88f, w * 0.72f, alphaColor(0xFF2E7F88.toInt(), 0.13f), 0x002E7F88)
        radial(canvas, w * 0.12f, h * 0.94f, w * 0.46f, alphaColor(0xFF8A6A3E.toInt(), 0.10f), 0x008A6A3E)
        drawBokeh(canvas, w, h, 0.8f)
    }

    private fun drawGestureBar(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.argb((alpha.coerceIn(0f, 1f) * 220f).toInt(), 255, 255, 255)
        val barW = dp(116f)
        val barH = dp(4f)
        val cy = h - dp(9f)
        canvas.drawRoundRect(
            r(w / 2f - barW / 2f, cy - barH / 2f, w / 2f + barW / 2f, cy + barH / 2f),
            barH / 2f, barH / 2f, fill,
        )
    }

    /** 暗角只压息屏世界：锁屏/桌面内容不该被压暗，故按息屏占比调强度。 */
    private fun drawVignette(canvas: Canvas, w: Float, h: Float) {
        val strength = layers.aodAlpha.coerceIn(0f, 1f)
        if (strength <= 0.002f) return
        val edge = (0x66 * strength).toInt().coerceIn(0, 255) shl 24
        fill.style = Paint.Style.FILL
        fill.shader = RadialGradient(
            w / 2f, h * 0.46f, maxOf(w, h) * 0.72f,
            intArrayOf(0x00000000, 0x00000000, edge),
            floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int = SceneSkyMath.lerpColor(a, b, t)

    private fun drawWallpaperBackground(canvas: Canvas, w: Float, h: Float, scrim: Float): Boolean {
        val effEdge = if (scrubP >= 0f) scrubEdge else edge
        val effT = if (scrubP >= 0f) scrubT else t
        val picked = backdropSource() ?: return false
        // 系统壁纸在边内从源态那张起步，目标态另一张由 drawTargetWallpaper 交叉淡入。
        val bitmap = if (effEdge != null && (picked === wallpaper || picked === homeWallpaper)) {
            wallpaperOf(effEdge.from) ?: picked
        } else {
            picked
        }
        logBackdrop("plain", bitmap)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.WHITE
        fill.alpha = 255
        val zoom = if (edge == null && scrubP < 0f && zoomSettleFrom <= 0f) {
            when (scene) {
                SceneState.LOCK -> SystemSceneMotion.WALLPAPER_SCALE_LOCK
                else -> SystemSceneMotion.WALLPAPER_SCALE_HOME
            }
        } else {
            sampleLayers()
            wallpaperZoom()
        }
        val box = BackdropFit.coverRect(w, h, bitmap.width, bitmap.height, zoom) ?: return false
        dst.set(box[0], box[1], box[2], box[3])
        src.set(0, 0, bitmap.width, bitmap.height)
        val aod = aodGlassWallpaper(scene)
        val layer = if (bitmap === wallpaper) requestEffectLayer(bitmap, w, h, aod) else null
        val visibility = EffectOverlayPolicy.visibilityAt(scene, effEdge, effT, aodWallpaper = aod)
        canvas.drawBitmap(bitmap, src, dst, fill)
        val layerBox = layer?.let { BackdropFit.coverRect(w, h, it.width, it.height, zoom) }
        if (layer != null && layerBox != null && EffectOverlayPolicy.drawable(visibility)) {
            src.set(0, 0, layer.width, layer.height)
            dst.set(layerBox[0], layerBox[1], layerBox[2], layerBox[3])
            iconPaint.alpha = EffectOverlayPolicy.alphaByte(visibility)
            canvas.drawBitmap(layer, src, dst, iconPaint)
            iconPaint.alpha = 255
        }
        drawTargetWallpaper(canvas, w, h, zoom, 0f, 0f, bitmap)
        fill.color = Color.argb((scrim.coerceIn(0f, 1f) * 255f).toInt(), 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, fill)
        return true
    }

    /**
     * 壁纸底图 + 效果层：构建门只看效果是否选中（选中即预处理，与当前态无关），
     * 显示门按跨三态可见度决定叠多少（息屏 0、锁屏/桌面 1）。
     */
    private fun drawEffectBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        backdrop: Bitmap?,
        effEdge: TransitionEdge?,
        effT: Float,
        state: SceneState = scene,
    ) {
        if (backdrop == null) {
            drawAmbientWallpaper(canvas, w, h)
            return
        }
        val aod = aodGlassWallpaper(state)
        val layer = requestEffectLayer(backdrop, w, h, aod)
        drawBitmapCover(canvas, backdrop, w, h, wallpaperZoom(), 0f, 0f)
        val visibility = EffectOverlayPolicy.visibilityAt(state, effEdge, effT, aodWallpaper = aod)
        if (layer != null && EffectOverlayPolicy.drawable(visibility)) {
            drawBitmapCover(canvas, layer, w, h, wallpaperZoom(), 0f, 0f, visibility)
        }
        drawTargetWallpaper(canvas, w, h, wallpaperZoom(), 0f, 0f, backdrop)
    }

    /** 景深视差选中且视图可见时才监听陀螺仪；其余情况立即注销并归零。 */
    private fun syncDepthSensor() {
        val want = isAttachedToWindow && rasterWindowVisible &&
            lockSpecialEffect == EffectCatalog.LOCK_SP_DEPTH_3D
        if (!want) {
            stopDepthSensor()
            return
        }
        if (depthSensorOn) return
        val gyro = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (gyro == null) {
            Log.w(TAG, "depth-sensor unavailable")
            return
        }
        depthSensorOn = true
        depthParallax.reset()
        depthLogAtMs = 0L
        sensorManager?.registerListener(depthGyroListener, gyro, SensorManager.SENSOR_DELAY_GAME)
        Log.d(TAG, "depth-sensor on sp=$lockSpecialEffect")
    }

    private fun stopDepthSensor() {
        if (depthSensorOn) {
            sensorManager?.unregisterListener(depthGyroListener)
            depthSensorOn = false
            Log.d(TAG, "depth-sensor off")
        }
        if (depthTickScheduled) {
            Choreographer.getInstance().removeFrameCallback(depthTick)
            depthTickScheduled = false
        }
        depthLastTickNanos = 0L
        depthDragging = false
        depthParallax.reset()
    }

    private fun scheduleDepthTick() {
        if (depthTickScheduled) return
        depthTickScheduled = true
        Choreographer.getInstance().postFrameCallback(depthTick)
    }

    /** 光栅选中且视图挂载可见时才监听陀螺仪；其余情况立即注销并归零。 */
    private fun syncRasterSensor() {
        val want = isAttachedToWindow && rasterWindowVisible &&
            lockSpecialEffect == EffectCatalog.LOCK_SP_LENTICULAR
        if (!want) {
            stopRasterSensor()
            return
        }
        if (rasterSensorOn) return
        val gyro = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (gyro == null) {
            Log.w(TAG, "raster-sensor unavailable")
            return
        }
        rasterSensorOn = true
        rasterIntegrator.reset()
        rasterMapper.reset()
        rasterMapper.gain = lockSpecialGyroGain
        rasterSpring.reset(0f)
        rasterSpringNanos = 0L
        rasterIndex = 0f
        sensorManager?.registerListener(rasterGyroListener, gyro, SensorManager.SENSOR_DELAY_GAME)
        Log.d(
            TAG,
            "raster-sensor on sp=$lockSpecialEffect gain=${rasterMapper.gain} gallery=$rasterGallerySize " +
                "end=${RasterRotationMotion.endAngleFor(rasterGallerySize)} " +
                "max=${RasterRotationMotion.maxAngleFor(rasterGallerySize)} " +
                "maxDur=${RasterRotationMotion.maxAngleDurationFor(rasterGallerySize)}",
        )
    }

    private fun stopRasterSensor() {
        if (rasterSensorOn) {
            sensorManager?.unregisterListener(rasterGyroListener)
            rasterSensorOn = false
            Log.d(TAG, "raster-sensor off")
        }
        if (rasterSpringScheduled) {
            Choreographer.getInstance().removeFrameCallback(rasterTick)
            rasterSpringScheduled = false
        }
        rasterSpringNanos = 0L
        rasterSpring.reset(0f)
        rasterMoving = false
        rasterIndex = 0f
        if (lockSpecialEffect != EffectCatalog.LOCK_SP_LENTICULAR) releaseRasterMedia()
    }

    /** 光栅图集按版次解码缓存：只在效果层构建线程里取。 */
    private fun rasterGalleryBitmaps(
        version: Int,
        images: List<String>,
    ): List<Bitmap?> = synchronized(rasterMediaLock) {
        if (version == rasterMediaVersion && rasterMediaImages.size == images.size) return rasterMediaImages
        rasterMediaImages.forEach { it?.recycle() }
        rasterMediaImages = images.map { RasterMediaRepository.decode(it) }
        rasterMediaVersion = version
        rasterMediaImages
    }

    /** 换走光栅时放掉素材缓存；不在渲染线程里强制回收，避免用到在途位图。 */
    private fun releaseRasterMedia() {
        synchronized(rasterMediaLock) {
            rasterMediaImages = emptyList()
            rasterMediaVersion = Int.MIN_VALUE
        }
    }

    /** 液态 Q 弹：按下冲量、单指拖动跟手、双指开合推拉；液态生效时消费手势。 */
    private fun handleSpringTouch(event: MotionEvent): Boolean {
        if (lockSpecialEffect != EffectCatalog.LOCK_SP_LIQUID) return false
        val w = phoneRect.width()
        val h = phoneRect.height()
        if (w < 4f || h < 4f) return false
        val lattice = ensureSpringLattice(w.toInt(), h.toInt())
        val speed = springSpeed()
        val localX = event.x - phoneRect.left
        val localY = event.y - phoneRect.top
        val nx = (localX / w).coerceIn(0f, 1f) * 2f - 1f
        val ny = 1f - (localY / h).coerceIn(0f, 1f) * 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                springLastX = localX
                springLastY = localY
                springPinchSpan = 0f
                lattice.touch(
                    nx, ny,
                    SpringLattice.TOUCH_IMPULSE_X * speed,
                    SpringLattice.TOUCH_IMPULSE_Y * speed,
                )
                ensureSpringTapRipple().tap(
                    (localX / w).coerceIn(0f, 1f),
                    (localY / h).coerceIn(0f, 1f),
                )
                bumpSpring()
                val now = SystemClock.uptimeMillis()
                if (now - springLogAtMs >= 1_000L) {
                    springLogAtMs = now
                    Log.d(TAG, "spring-touch x=$localX y=$localY speed=$speed")
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> springPinchSpan = springSpan(event)
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val span = springSpan(event)
                    if (springPinchSpan > 1f && span > 1f) {
                        val amount = ((span - springPinchSpan) / springPinchSpan).coerceIn(-0.2f, 0.2f)
                        if (abs(amount) > 0.002f) {
                            val cx = (event.getX(0) + event.getX(1)) * 0.5f - phoneRect.left
                            val cy = (event.getY(0) + event.getY(1)) * 0.5f - phoneRect.top
                            lattice.pinch(
                                (cx / w).coerceIn(0f, 1f) * 2f - 1f,
                                1f - (cy / h).coerceIn(0f, 1f) * 2f,
                                amount,
                                speed,
                            )
                        }
                    }
                    springPinchSpan = span
                } else {
                    val dx = (localX - springLastX) / w * 2f
                    val dy = -(localY - springLastY) / h * 2f
                    if (abs(dx) + abs(dy) > 1e-5f) lattice.drag(nx, ny, dx, dy, speed)
                    springLastX = localX
                    springLastY = localY
                }
                bumpSpring()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // 抬起的手指可能是 0 号：拖动基准换到仍在屏上的手指，下一段 MOVE 不吃进累计位移。
                val keep = if (event.actionIndex == 0) 1 else 0
                if (keep < event.pointerCount) {
                    springLastX = event.getX(keep) - phoneRect.left
                    springLastY = event.getY(keep) - phoneRect.top
                }
                springPinchSpan = 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> springPinchSpan = 0f
            else -> return false
        }
        return true
    }

    private var springLastX = 0f
    private var springLastY = 0f
    private var springPinchSpan = 0f
    private var springSpeedCache = 1f
    private var springSpeedReadAt = 0L

    private fun springSpan(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** 液态速度滑杆：预览与 hook 同读一个键，1s 惰性缓存。 */
    private fun springSpeed(): Float {
        val now = SystemClock.uptimeMillis()
        if (now - springSpeedReadAt < 1_000L) return springSpeedCache
        springSpeedReadAt = now
        springSpeedCache = runCatching {
            EffectConfigStore.read(context).param(EffectParams.LOCK_SP_SPEED).coerceIn(0.2f, 3f)
        }.getOrDefault(springSpeedCache)
        return springSpeedCache
    }

    private fun bumpSpring() {
        springFrame++
        springLastNanos = 0L
        scheduleSpring()
        invalidate()
    }

    private fun scheduleSpring() {
        if (springScheduled) return
        springScheduled = true
        Choreographer.getInstance().postFrameCallback(springTick)
    }

    private fun ensureSpringLattice(w: Int, h: Int): SpringLattice {
        val current = springLattice
        if (current != null && springWidth == w && springHeight == h) return current
        val lattice = SpringLattice(w, h)
        springLattice = lattice
        springWidth = w
        springHeight = h
        springFrame = 0
        springTapRipple?.reset()
        return lattice
    }

    private fun ensureSpringTapRipple(): TapRipple {
        val current = springTapRipple
        if (current != null) return current
        val created = TapRipple()
        springTapRipple = created
        return created
    }

    /** 弹簧格子与触摸涟漪合成一个位移场：涟漪按原版焦散法线方向折射。 */
    private fun springField(lattice: SpringLattice, base: Bitmap): LiquidEffectMath.Field {
        val snapshot = lattice.snapshot()
        val taps = springTapRipple?.taps() ?: emptyList()
        if (taps.isEmpty()) return snapshot
        val ratio = base.width.toFloat() / base.height.toFloat()
        val normals = ensureSpringNormals(base)
        val ripple = if (normals != null) {
            LiquidEffectMath.tapFieldWithNormals(normals, base.width, base.height, taps, ratio)
        } else {
            LiquidEffectMath.tapField(taps, ratio)
        }
        val tmp = FloatArray(2)
        return LiquidEffectMath.Field { u, v, out ->
            snapshot.displacementAt(u, v, out)
            ripple.displacementAt(u, v, tmp)
            out[0] += tmp[0]
            out[1] += tmp[1]
        }
    }

    /** 预览当前面生效的特殊效果强度：液态效果按减弱开关打折，其余原样。 */
    private fun effectiveSpecialIntensity(): Float = GlassWeakPolicy.intensity(
        scene, lockSpecialEffect, lockSpecialIntensity, aodGlassWeak, lockGlassWeak,
    )

    /** 预览效果层的焦散法线场，按底图身份+尺寸+强度缓存一次（在扭曲线程内调用）。 */
    private fun ensureSpringNormals(base: Bitmap): FloatArray? {
        val intensity = effectiveSpecialIntensity()
        val key = "${System.identityHashCode(base)}|${base.width}x${base.height}|$intensity"
        if (key == springNormalKey) return springNormalField
        val field = try {
            LiquidEffectRenderer.normalField(base.width, base.height, intensity, 0f)
        } catch (t: Throwable) {
            null
        }
        springNormalField = field
        springNormalKey = key
        return field
    }

    /** 液态触摸：静态液态图只合成一次，触摸期只对缓存图做位移重采样。 */
    private fun liquidFrame(): Bitmap? {
        val static = effectLayer ?: return null
        if (static.isRecycled) return null
        val identity = System.identityHashCode(static)
        val key = "$identity|f=$springFrame"
        val cached = liquidWarpLayer
        if (key == liquidWarpKey && cached != null && !cached.isRecycled) return cached
        if (!liquidWarpBusy) {
            val lattice = springLattice
            if (lattice != null) {
                liquidWarpBusy = true
                Thread({
                    val out = LiquidEffectRenderer.warp(static, springField(lattice, static))
                    post {
                        liquidWarpBusy = false
                        if (out != null) {
                            liquidWarpLayer?.recycle()
                            liquidWarpLayer = out
                            liquidWarpKey = key
                            invalidate()
                        }
                    }
                }, "aod-liquid-warp").apply { isDaemon = true }.start()
            }
        }
        return if (liquidWarpKey.startsWith("$identity|") && cached != null && !cached.isRecycled) {
            cached
        } else {
            static
        }
    }

    /** 效果参数一变就按当前预览尺寸预热，不等切到锁屏才构建。 */
    private fun warmEffectLayer() {
        if (!EffectOverlayPolicy.needsBuild(lockWallpaperEffect, lockSpecialEffect)) return
        val pw = phoneRect.width()
        val ph = phoneRect.height()
        if (pw < 2f || ph < 2f) return
        val bitmap = backdropSource() ?: return
        logBackdrop("warm", bitmap)
        requestEffectLayer(bitmap, pw, ph, aodGlassWallpaper(scene))
        if (lockSpecialEffect == EffectCatalog.LOCK_SP_BOKEH ||
            lockSpecialEffect == EffectCatalog.LOCK_SP_DEPTH_3D
        ) {
            requestSubjectLayer(pw, ph)
        }
    }

    /**
     * 液态效果区掩码：与原版 area=2 同口径取主体抠图，按底图身份缓存。
     *
     * 只在效果层构建线程调用；失败按同一键缓存空值，换底图才重跑。
     */
    private fun liquidMaskFor(bitmap: Bitmap, w: Int, h: Int): SubjectMask? {
        val key = "${System.identityHashCode(bitmap)}:${bitmap.width}x${bitmap.height}:${w}x$h"
        if (key == liquidMaskKey) return liquidMaskCache
        AiunitMattingSource.ensureInstalled(context)
        if (!SubjectMaskProvider.installed()) {
            Lg.i(TAG, "liquid mask skipped: source absent")
            liquidMaskKey = key
            liquidMaskCache = null
            return null
        }
        val mask = runCatching { SubjectMaskProvider.maskFor(bitmap, w, h) }.getOrElse {
            Lg.w(TAG, "liquid mask failed ${it.javaClass.simpleName}:${it.message}")
            null
        }
        liquidMaskKey = key
        liquidMaskCache = mask
        if (mask != null) {
            Lg.i(TAG, "liquid mask ready ${mask.width}x${mask.height} coverage=${"%.3f".format(mask.coverage())}")
        }
        return mask
    }

    /**
     * 逐像素回混 wall*(1-m)+effect*m，与 hook 同口径；尺寸不一致返回 null。
     *
     * 只在效果层构建线程调用，掩码按目标尺寸双线性放大。
     */
    private fun blendAreaMask(wall: Bitmap, effect: Bitmap, mask: SubjectMask): Bitmap? {
        val w = effect.width
        val h = effect.height
        if (w <= 0 || h <= 0 || wall.width != w || wall.height != h) return null
        val fitted = mask.resampled(w, h)
        val effectPixels = IntArray(w * h)
        val wallPixels = IntArray(w * h)
        effect.getPixels(effectPixels, 0, w, 0, 0, w, h)
        wall.getPixels(wallPixels, 0, w, 0, 0, w, h)
        val alpha = fitted.alpha
        for (i in effectPixels.indices) {
            val m = alpha[i].toInt() and 0xFF
            if (m == 0) {
                effectPixels[i] = wallPixels[i]
            } else if (m < 255) {
                effectPixels[i] = blendArgb(wallPixels[i], effectPixels[i], m / 255f)
            }
        }
        return Bitmap.createBitmap(effectPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blendArgb(base: Int, effect: Int, f: Float): Int {
        val inv = 1f - f
        val a = ((base ushr 24 and 0xFF) * inv + (effect ushr 24 and 0xFF) * f).toInt().coerceIn(0, 255)
        val r = ((base shr 16 and 0xFF) * inv + (effect shr 16 and 0xFF) * f).toInt().coerceIn(0, 255)
        val g = ((base shr 8 and 0xFF) * inv + (effect shr 8 and 0xFF) * f).toInt().coerceIn(0, 255)
        val b = ((base and 0xFF) * inv + (effect and 0xFF) * f).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 全景息屏 + 魅族玻璃：AOD 档才叠效果（alive glassState(0) 真值）；
     * 液态/光栅/闪卡在 AOD 无真值，维持不可见。
     */
    private fun aodGlassWallpaper(state: SceneState): Boolean =
        state == SceneState.AOD &&
            style.wallpaperBackdrop &&
            MeizuGlassRenderer.kindOf(lockWallpaperEffect) != null

    /** 复制一份再整体压暗：入参壁纸归持有方，不能原地改。 */
    private fun dimCopy(src: Bitmap, dim: Float): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
        val paint = Paint()
        paint.color = Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        Canvas(out).drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), paint)
        return out
    }

    /**
     * 取当前效果处理后的整屏壁纸：贴图类做法线折射，模糊走糊底管线。
     *
     * 景深不在此列：主体层要压在时钟之上，走 [requestSubjectLayer]。
     * 处理放后台线程，首帧先用原壁纸，算好再刷一次。
     */
    private fun requestEffectLayer(bitmap: Bitmap, w: Float, h: Float, aod: Boolean = false): Bitmap? {
        val wp = lockWallpaperEffect
        val sp = lockSpecialEffect
        val meizu = MeizuGlassRenderer.kindOf(wp)
        val textured = EffectTextureCatalog.hasTexture(wp)
        val blurred = wp == EffectCatalog.LOCK_WP_BLUR
        val liquid = sp == EffectCatalog.LOCK_SP_LIQUID
        val raster = sp == EffectCatalog.LOCK_SP_LENTICULAR
        val flash = sp == EffectCatalog.LOCK_SP_FLASH_CARD ||
            sp == EffectCatalog.LOCK_SP_FLASH_CARD_D2 ||
            sp == EffectCatalog.LOCK_SP_FLASH_CARD_D3 ||
            sp == EffectCatalog.LOCK_SP_FLASH_CARD_D4 ||
            sp == EffectCatalog.LOCK_SP_FLASH_CARD_D5
        if (meizu == null && !textured && !blurred && !liquid && !raster && !flash) return null
        if (!liquid && liquidWarpLayer != null) {
            liquidWarpLayer?.recycle()
            liquidWarpLayer = null
            liquidWarpKey = ""
        }
        val size = EffectOverlayPolicy.targetSize(w.toInt(), h.toInt())
        val tw = size[0].coerceAtLeast(1)
        val th = size[1].coerceAtLeast(1)
        val wpIntensity = lockWallpaperIntensity
        val wpBlur = lockWallpaperBlur
        // 液态效果按预览当前面（息屏/锁屏）套减弱开关，与真机两侧同口径。
        val spIntensity = effectiveSpecialIntensity()
        val rasterIdx = rasterIndex
        val rasterMedia = if (raster) RasterMediaRepository.read(context) else null
        val rasterImages = if (raster) {
            RasterGallery.images(rasterMedia?.cover, rasterMedia?.img1, rasterMedia?.img2)
        } else {
            emptyList()
        }
        if (raster) rasterGallerySize = rasterImages.size.coerceAtLeast(2)
        val rasterVersion = RasterMediaSlots.identity(rasterMedia)
        val rasterLowQuality = rasterMoving
        val key = "$wp|$sp|$wpIntensity|$wpBlur|$spIntensity|$tw|$th|${bitmap.width}x${bitmap.height}|${System.identityHashCode(bitmap)}" +
            "|ar=$lockSpecialArea|mk=${effectMaskText?.hashCode() ?: 0}|pt=${effectPatternText?.hashCode() ?: 0}" +
            "|rg=$liquidRefraction|aod=${if (aod) 1 else 0}" +
            when {
                raster -> "|r=$rasterIdx|m=$rasterVersion|lq=${if (rasterLowQuality) 1 else 0}"
                else -> ""
            }
        if (key == effectLayerKey) return if (liquid) liquidFrame() ?: effectLayer else effectLayer
        if (effectLoading) {
            // 建层期间又来了新参数：记下来，等这轮结束按最新键补建，避免新配置被吞掉
            effectPending = true
            return if (liquid) liquidFrame() ?: effectLayer else effectLayer
        }
        effectLoading = true
        Lg.i(
            TAG,
            "effect layer build wp=$wp sp=$sp wpI=$wpIntensity wpB=$wpBlur spI=$spIntensity rg=$liquidRefraction aod=$aod " +
                "media=${rasterImages.size} " +
                "spring=$springFrame lowQ=$rasterLowQuality size=${tw}x$th",
        )
        val assets = context.assets
        Thread({
            var fail: Throwable? = null
            val out = runCatching {
                val base = Bitmap.createScaledBitmap(bitmap, tw, th, true)
                // 壁纸效果先出底，特殊效果再压上去：双槽选中时与 hook 一样两层都画。
                val wallBase = when {
                    meizu != null -> {
                        val fog = if (meizu == MeizuGlassRenderer.FOG) MeizuGlassRenderer.fogTextures() else null
                        // 玻璃帧自带壁纸：AOD 档先压暗底图，否则原亮度帧会盖掉世界层调暗底
                        val meizuBase = if (aod) dimCopy(base, SystemSceneMotion.DIM_AOD) else base
                        val out = MeizuGlassRenderer.render(
                            meizuBase, meizu, tw, th, wpIntensity, fog?.first, fog?.second, aod = aod,
                        ) ?: meizuBase
                        if (meizuBase !== base && out !== meizuBase) meizuBase.recycle()
                        out
                    }
                    textured -> {
                        val spec = EffectTextureCatalog.find(wp)!!
                        val normal = EffectTextureRenderer.decode(assets, spec.texturePath)
                        if (normal == null) base else {
                            // 0 档沿用普通组；滑杆 >0 切原版 `.Blur` 参数组，半径按滑杆比例放大
                            val backdrop = if (EffectTextureCatalog.needsBlurAt(spec, wpBlur)) {
                                AodBitmap.blurGaussian(
                                    base,
                                    EffectTextureCatalog.blurStep(spec, wpBlur),
                                    EffectTextureCatalog.blurRadius(spec, wpBlur),
                                    tw.toFloat() / bitmap.width,
                                )
                            } else {
                                base
                            }
                            val composed = EffectTextureRenderer.compose(
                                backdrop, normal, spec, tw, th,
                                EffectTextureCatalog.usesBlurVariant(spec, wpBlur),
                            )
                            normal.recycle()
                            if (backdrop !== base) backdrop.recycle()
                            composed
                        }
                    }
                    blurred -> TiltShiftRenderer.blurred(base, 18f).let { full ->
                        val outB = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                        Canvas(outB).drawBitmap(full, null, android.graphics.RectF(0f, 0f, tw.toFloat(), th.toFloat()), null)
                        full.recycle()
                        outB
                    }
                    else -> base
                }
                val family = EffectAreaPolicy.familyOf(sp)
                val areaKind = EffectAreaPolicy.kindOf(lockSpecialArea, family)
                val areaMask = when (areaKind) {
                    EffectAreaPolicy.Kind.FULL -> null
                    EffectAreaPolicy.Kind.SUBJECT -> liquidMaskFor(wallBase, tw, th)
                    EffectAreaPolicy.Kind.BACKGROUND -> liquidMaskFor(wallBase, tw, th)?.inverted()
                    EffectAreaPolicy.Kind.CUSTOM -> SpecialAssetLoader.mask(effectMaskText, tw, th)
                }
                // custom 蒙版缺失按契约退整屏，避免效果整块消失
                val effectiveMask =
                    if (areaKind == EffectAreaPolicy.Kind.CUSTOM && areaMask == null) null else areaMask
                val result = when {
                    liquid -> LiquidEffectRenderer.render(
                        wallBase, tw, th, spIntensity,
                        mask = effectiveMask,
                        refractionGear = liquidRefraction,
                    ) ?: wallBase
                    raster -> {
                        val gallery = rasterGalleryBitmaps(rasterVersion, rasterImages)
                        val frame = RasterGallery.frame(rasterIdx, gallery.size)
                        val source = gallery.getOrNull(frame.a) ?: wallBase
                        val second = gallery.getOrNull(frame.b)
                        RasterEffectRenderer.render(
                            source, tw, th, spIntensity,
                            progress = frame.progressM,
                            sourceB = second,
                            progressA = frame.progressA,
                            direction = frame.direction,
                            deriveSecond = second == null,
                            lowQuality = rasterLowQuality,
                        ) ?: source
                    }
                    flash -> when (sp) {
                        EffectCatalog.LOCK_SP_FLASH_CARD_D2 ->
                            FlashCardEffectRenderer.renderD2(wallBase, tw, th, spIntensity) ?: wallBase
                        EffectCatalog.LOCK_SP_FLASH_CARD_D3 ->
                            FlashCardEffectRenderer.renderD3(wallBase, tw, th, spIntensity) ?: wallBase
                        EffectCatalog.LOCK_SP_FLASH_CARD_D4 ->
                            FlashCardEffectRenderer.renderD4(wallBase, tw, th, spIntensity) ?: wallBase
                        EffectCatalog.LOCK_SP_FLASH_CARD_D5 -> {
                            val pattern = SpecialAssetLoader.pattern(effectPatternText)
                            FlashCardEffectRenderer.renderD5(
                                wallBase, tw, th, spIntensity,
                                pattern = pattern?.pixels,
                                patternWidth = pattern?.width ?: 0,
                                patternHeight = pattern?.height ?: 0,
                            ) ?: wallBase
                        }
                        else -> FlashCardEffectRenderer.render(wallBase, tw, th, spIntensity) ?: wallBase
                    }
                    else -> wallBase
                }
                // 液态已在渲染器内按掩码合成；闪卡/光栅在此逐像素回混
                val masked = if (!liquid && effectiveMask != null && result !== wallBase) {
                    val blended = blendAreaMask(wallBase, result, effectiveMask)
                    if (blended != null && blended !== result) result.recycle()
                    blended ?: result
                } else {
                    result
                }
                if (masked !== wallBase && wallBase !== base) wallBase.recycle()
                if (masked !== base) base.recycle()
                masked
            }.getOrElse {
                fail = it
                null
            }
            post {
                effectLoading = false
                if (out != null) {
                    if (!liquid) effectLayer?.recycle()
                    effectLayer = out
                    effectLayerKey = key
                    Lg.i(TAG, "effect layer ready wp=$wp sp=$sp")
                } else {
                    Lg.w(TAG, "effect layer failed wp=$wp sp=$sp err=${fail?.javaClass?.simpleName}:${fail?.message}")
                }
                invalidate()
                if (effectPending) {
                    effectPending = false
                    Lg.i(TAG, "effect layer rebuild for pending config")
                    warmEffectLayer()
                }
            }
        }, "aod-effect-layer").apply { isDaemon = true }.start()
        return if (liquid) liquidFrame() ?: effectLayer else effectLayer
    }

    /**
     * 景深主体层：抠出主体后叠在时钟之上。
     *
     * 掩码来源未接入时不画（不拿移轴糊化冒充），只按底图身份记一条原因。
     */
    private fun requestSubjectLayer(w: Float, h: Float): Bitmap? {
        val bitmap = backdropSource() ?: return null
        val size = EffectOverlayPolicy.targetSize(w.toInt(), h.toInt())
        val tw = size[0].coerceAtLeast(1)
        val th = size[1].coerceAtLeast(1)
        val key = "$tw|$th|${bitmap.width}x${bitmap.height}|${System.identityHashCode(bitmap)}"
        if (key == subjectLayerKey) return subjectLayer
        if (key == subjectFailKey && SystemClock.uptimeMillis() - subjectFailAt < SUBJECT_RETRY_MS) {
            return null
        }
        if (subjectLoading) return null
        AiunitMattingSource.ensureInstalled(context)
        if (!SubjectMaskProvider.installed()) {
            if (key != subjectWarnKey) {
                subjectWarnKey = key
                Lg.i(TAG, "subject layer skipped: mask source absent ${tw}x$th")
            }
            return null
        }
        subjectLoading = true
        Thread({
            var fail: Throwable? = null
            val out = runCatching {
                val mask = SubjectMaskProvider.maskFor(bitmap, tw, th) ?: return@runCatching null
                SubjectLayerRenderer.render(bitmap, tw, th, mask)
            }.getOrElse {
                fail = it
                null
            }
            post {
                subjectLoading = false
                if (out != null) {
                    subjectFailKey = ""
                    subjectLayer?.recycle()
                    subjectLayer = out
                    subjectLayerKey = key
                    Lg.i(TAG, "subject layer ready ${tw}x$th")
                } else {
                    subjectFailKey = key
                    subjectFailAt = SystemClock.uptimeMillis()
                    Lg.w(TAG, "subject layer failed ${tw}x$th err=${fail?.javaClass?.simpleName}:${fail?.message}")
                }
                invalidate()
            }
        }, "aod-subject-layer").apply { isDaemon = true }.start()
        return subjectLayer
    }

    private fun radial(canvas: Canvas, cx: Float, cy: Float, radius: Float, center: Int, edge: Int) {
        fill.style = Paint.Style.FILL
        fill.shader = RadialGradient(cx, cy, radius, center, edge, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null
    }

    private fun alphaColor(color: Int, alpha: Float): Int = Color.argb(
        (alpha.coerceIn(0f, 1f) * 255f).toInt(),
        Color.red(color), Color.green(color), Color.blue(color),
    )

    private fun refreshTime() {
        val now = LocalDateTime.now()
        timeText = ClockText.time(now, android.text.format.DateFormat.is24HourFormat(context))
        dateText = ClockText.date(now)
    }

    private fun scheduleMinuteTick() {
        removeCallbacks(minuteTick)
        val delay = 60_000L - System.currentTimeMillis() % 60_000L
        postDelayed(minuteTick, delay)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        rasterWindowVisible = visibility == VISIBLE
        syncRasterSensor()
        syncDepthSensor()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestAppIcons()
        requestSceneSky()
        syncPhotoStyle(style.id)
        syncLensSource()
        refreshTime()
        scheduleMinuteTick()
        syncMotionTick()
        syncRasterSensor()
        syncDepthSensor()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(minuteTick)
        stopLensTick()
        clockTailEdge = null
        if (clockTailScheduled) {
            Choreographer.getInstance().removeFrameCallback(clockTailTick)
            clockTailScheduled = false
        }
        zoomSettleFrom = 0f
        scrubEdge = null
        if (zoomSettleScheduled) {
            Choreographer.getInstance().removeFrameCallback(zoomSettleTick)
            zoomSettleScheduled = false
        }
        photoSequence?.close()
        photoSequence = null
        photoFrame = null
        handPaintRenderer?.close()
        handPaintRenderer = null
        handPaintSide = -1
        photoRenderer.forgetReveal()
        revealCache?.recycle()
        revealCache = null
        revealCacheKey = null
        stopRasterSensor()
        stopDepthSensor()
        if (springScheduled) {
            Choreographer.getInstance().removeFrameCallback(springTick)
            springScheduled = false
        }
        springLattice = null
        liquidWarpLayer?.recycle()
        liquidWarpLayer = null
        liquidWarpKey = ""
        super.onDetachedFromWindow()
    }

    private var batteryPercentCache: Int? = null
    private var batteryCheckedAtMs = 0L

    /** 电量按 15s TTL 惰性读：静止期只在分钟刷新或重绘时取一次。 */
    private fun batteryPercent(): Int? {
        val now = SystemClock.uptimeMillis()
        if (now - batteryCheckedAtMs < 15_000L) return batteryPercentCache
        batteryCheckedAtMs = now
        batteryPercentCache = runCatching {
            context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 }
        }.getOrNull()
        return batteryPercentCache
    }

    /** 场景底图一次性后台解码，缺资源时回退程序化天空。 */
    private fun requestSceneSky() {
        if (sceneSky != null || sceneSkyLoading) return
        sceneSkyLoading = true
        Thread({
            val bitmap = runCatching {
                context.assets.open("aod/scene_sky.webp").use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull()
            post {
                sceneSky = bitmap
                sceneSkyLoading = false
                syncLensSource()
                warmEffectLayer()
                invalidate()
            }
        }, "aod-scene-sky").start()
    }

    /** 图标取系统原厂资源；一次性后台加载，不阻塞首帧。 */
    private fun requestAppIcons() {
        if (iconsRequested) return
        iconsRequested = true
        val appContext = context.applicationContext ?: context
        Thread({
            val loaded = HomeIconSource.resolve(appContext)
            post {
                homeIcons = loaded
                iconBitmapCache.clear()
                invalidate()
            }
        }, "aod-app-icons").apply { isDaemon = true }.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableW = MeasureSpec.getSize(widthMeasureSpec).toFloat()
        val availableH = MeasureSpec.getSize(heightMeasureSpec).toFloat()
        setMeasuredDimension(
            availableW.toInt().coerceAtLeast(1),
            availableH.toInt().coerceAtLeast(1),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        screen = ScreenMetrics(w.toFloat(), h.toFloat(), density)
        uiScale = min(w / (360f * density), h / (800f * density)).coerceAtLeast(0.1f)
    }

    private fun r(left: Float, top: Float, right: Float, bottom: Float): RectF =
        rect.apply { set(left, top, right, bottom) }

    private fun dp(value: Float): Float = value * density * uiScale

    private fun sp(value: Float): Float = value * scaled * uiScale

    private companion object {
        const val TAG = "AodPreview"
        const val PREVIEW_ASPECT = com.coloros16.liquidglass.engine.SCREEN_ASPECT

        /** 月球环境光，与 hook 世界层同源。 */

        /** 预览逐帧通道的节流：边内要抓中间帧，静止只要端点。 */
        const val PREVIEW_FRAME_IN_EDGE_MS = 120L
        const val PREVIEW_FRAME_IDLE_MS = 800L

        /** 主体层失败退避：同一底图失败后一分钟内不再重试，避免每帧重开线程。 */
        const val SUBJECT_RETRY_MS = 60_000L

        /** 液态弹簧位移低于该值视为静止，停掉帧回调。 */
        const val SPRING_EPS = 0.0005f

        /** 触摸涟漪强度低于该值视为静止（位移按 0.1 倍折算，与 SPRING_EPS 同口径）。 */
        const val SPRING_TAP_EPS = 0.005f

        /** 底图亮度采样的步进（像素）。 */
        const val BRIGHT_SAMPLE_STEP = 16

        /** 锁屏浮层错峰槽位：天气行 0、通知卡 1。 */
        const val LOCK_WEATHER_INDEX = 0
        const val LOCK_CARD_INDEX = 1

        /** 锁屏浮层逐元素错峰行程（屏高归一化，调用方乘屏高）。 */
        const val LOCK_STAGGER_TRAVEL = 0.06f

        /** 圆窗退场行程：窗口自身快速收拢，内容只需小幅让位即被送出窗。 */
        const val LOCK_STAGGER_EXIT_TRAVEL = 0.30f

        /** 方窗退场行程：方窗收拢慢，同行程下内容会原地淡没，需更大让位。 */
        const val LOCK_STAGGER_EXIT_TRAVEL_SQUARE = 0.44f

        /** 圆窗通知卡退场行程：卡片底沿比天气行低，同行程下淡没时仍在窗内。 */
        const val LOCK_STAGGER_EXIT_TRAVEL_CARD = 0.49f

        /** 方窗通知卡退场行程：方窗在卡片可见期内几乎不裁切，只能靠自身走出屏顶。 */
        const val LOCK_STAGGER_EXIT_TRAVEL_CARD_SQUARE = 0.58f

        /** 桌面层错峰行程：入场轻微暗示，与锁屏同量级。 */
        const val HOME_STAGGER_TRAVEL = 0.06f

        /** 桌面层退场行程：整层同相位，保证每个图标被窗口裁掉前都已位移。 */
        const val HOME_STAGGER_EXIT_TRAVEL = 0.10f

        /** 落位补间诊断节流窗：取补间时长的约 1/4，保证整段能采到多条中间帧。 */
        const val ZOOM_SETTLE_LOG_GAP_MS = WallpaperZoomSettle.SETTLE_MS / 4L

        /** 接缝配方覆盖的六条边（揭开两条 + 推移四条）。 */
        val SEAM_EDGES = listOf(
            TransitionEdge.AOD_TO_LOCK, TransitionEdge.LOCK_TO_AOD,
            TransitionEdge.LOCK_TO_HOME, TransitionEdge.HOME_TO_LOCK,
            TransitionEdge.AOD_TO_HOME, TransitionEdge.HOME_TO_AOD,
        )


        /** 播放期场景时间曲线：贝塞尔；拖动仍 1:1。 */
        private val SCENE_PLAY_CURVE = com.coloros16.liquidglass.engine.CubicBezierEasing(0.33f, 0f, 0.67f, 1f)
        val LOCK_CLOCK_COLOR = ClockLayout.LOCK_CLOCK_COLOR
        val HOME_CLOCK_COLOR = ClockLayout.HOME_CLOCK_COLOR
    }
}
