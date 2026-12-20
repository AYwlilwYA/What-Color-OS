package com.coloros16.liquidglass.hook.aod

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import com.coloros16.liquidglass.engine.AodBodyScene
import com.coloros16.liquidglass.engine.AodClockEntry
import com.coloros16.liquidglass.engine.AodDrift
import com.coloros16.liquidglass.engine.AodPhotoRequests
import com.coloros16.liquidglass.engine.AodStaticSource
import com.coloros16.liquidglass.engine.BackdropFit
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.engine.BackdropSourcePolicy
import com.coloros16.liquidglass.engine.ExitFadeState
import com.coloros16.liquidglass.engine.FadeSlew
import com.coloros16.liquidglass.engine.HandPaintGeometry
import com.coloros16.liquidglass.engine.AodSketch
import com.coloros16.liquidglass.engine.GalaxyLight
import com.coloros16.liquidglass.engine.HandPaintSilk
import com.coloros16.liquidglass.engine.HandPaintSource
import com.coloros16.liquidglass.engine.HandPaintTimeline
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.LunarDate
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneHandoff
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.MoonScenePhrase
import com.coloros16.liquidglass.engine.PhotoRevealPolicy
import com.coloros16.liquidglass.engine.PhotoStyle
import com.coloros16.liquidglass.engine.PhotoStyleMotion
import com.coloros16.liquidglass.engine.PortraitSource
import com.coloros16.liquidglass.engine.RetryBackoff
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.WorldCenterPolicy
import com.coloros16.liquidglass.config.ElementOffsetStore
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import com.coloros16.liquidglass.engine.edit.ElementOffsetTimeline
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.hook.liveOnLock
import com.coloros16.liquidglass.hook.DeviceHandPaint
import com.coloros16.liquidglass.hook.HookAssetSource
import com.coloros16.liquidglass.hook.RuntimeWorkPolicy
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.AodLensRenderer
import com.coloros16.liquidglass.ui.aod.AodBodyAssets
import com.coloros16.liquidglass.ui.aod.SuperScenePainter
import com.coloros16.liquidglass.ui.aod.AodSceneSpec
import com.coloros16.liquidglass.ui.aod.HandPaintRenderer
import com.coloros16.liquidglass.ui.aod.PhotoFrameSequence
import com.coloros16.liquidglass.ui.aod.PhotoSceneRenderer
import io.github.libxposed.api.XposedInterface
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 息屏世界层：按样式契约画镜片世界，压在遮罩与压暗之下、系统内容之上。
 *
 * 求值全部走引擎（SailLensMotion），渲染复用预览侧同一份镜片渲染器，
 * 两侧共用真值不各写一套。壁纸源事件驱动解码 + 单飞，无轮询。
 */
object AodWorldLayer {

    private const val TAG = "LgAodWorld"
    private const val THROTTLE_MS = 2000L
    private const val FAST_THROTTLE_MS = 120L
    private const val MAX_DECODE_DIM = 1440
    private const val SCENE_SKY_ASSET = "aod/scene_sky.webp"

    /** 人像画布无底图时的基色，与预览侧同色。 */
    private const val PORTRAIT_BASE_COLOR = 0xFF02040A.toInt()

    /** 月面夜面环境光，与壁纸月球着色器同值。 */
    private val moonRest = floatArrayOf(0f, MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE], MoonSceneCamera.MOON_Z)

    /** 退出淡出追赶状态的闲置复位阈值：隔这么久再画说明是新一圈转场。 */
    private const val FADE_SLEW_IDLE_MS = 250L

    /** 按来源请求壁纸解码的重试额度与最小间隔。 */
    private const val WALL_REQUEST_MAX = 3
    private const val WALL_REQUEST_RETRY_MS = 2000L

    /** 解码失败后把请求键置成该哨兵：既不是空串（不触发清位图），也不等于原 URI（下次还会重试）。 */
    private const val RETRY_PENDING = "\u0000retry"

    /** 底图绘制后的空回调默认值；具名常量避免默认参里的花括号干扰源码扫描。 */
    private val NOOP: () -> Unit = {}

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val fastAt = ConcurrentHashMap<String, Long>()
    private var fastDoneEdge: TransitionEdge? = null
    private val worker = RuntimeWorkPolicy.executor("lg-aod-world")
    private val photoWorker = RuntimeWorkPolicy.executor("lg-aod-photo")
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val decoding = AtomicBoolean(false)
    private var refreshImages = true

    @Volatile private var wallpaper: Bitmap? = null
    @Volatile private var wallpaperId = -1

    /** 桌面壁纸：锁屏/桌面分设两张图时，边内按目标态可见度交叉叠上来。 */
    @Volatile private var homeWallpaper: Bitmap? = null
    @Volatile private var homeWallpaperId = -1

    /** 当前绘制帧的边与进度：底图取源态、目标态图按可见度叠。 */
    private var frameEdge: TransitionEdge? = null
    private var frameT = 0f
    private val crossfadeLayers = SystemSceneMotion.Layers()

    /** 当前底图取的是哪一面壁纸（FLAG_LOCK / FLAG_SYSTEM），与 id 一起判重。 */
    @Volatile private var wallpaperFlag = 0

    @Volatile private var stylePhoto: Bitmap? = null
    @Volatile private var stylePhotoUri = ""
    /** 用户配置的原始 URI；与受理键分开，失败后受理键变哨兵但这里仍是真值供重试。 */
    @Volatile private var stylePhotoOrigin = ""
    private val stylePhotoLoading = AodPhotoRequests()
    /** 用户照片连续解码失败次数与下次允许重试时刻；提供方（模块 App 进程）没起来时靠它退避重试。 */
    @Volatile private var stylePhotoFails = 0
    @Volatile private var stylePhotoRetryAt = 0L

    /** 模块场景底图：壁纸与用户照片都不可用时的第三路，与预览侧同一素材。 */
    @Volatile private var sceneSky: Bitmap? = null
    private val sceneSkyLoading = AtomicBoolean(false)
    @Volatile private var sceneSkyMissLogged = false

    @Volatile private var framePhotoBitmap: Bitmap? = null
    @Volatile private var framePhotoUri = ""
    @Volatile private var framePhotoOrigin = ""
    private val framePhotoLoading = AodPhotoRequests()
    @Volatile private var framePhotoFails = 0
    @Volatile private var framePhotoRetryAt = 0L
    @Volatile private var coverAspect = 0f
    @Volatile private var renderer: AodLensRenderer? = null
    private var superPainter: SuperScenePainter? = null
    private val moonRot = FloatArray(9)
    private val moonLight = floatArrayOf(0f, 0f, -1f)
    private var moonLightDay: LocalDate? = null
    private var lightKind: Scene3DKind? = null
    private val moonBasePaint = Paint()
    @Volatile private var sourceKey: Bitmap? = null
    @Volatile private var liveWallpaper = false
    @Volatile private var liveLockWallpaper = false
    @Volatile private var wallpaperGeneration = 0L
    @Volatile private var decodeMissLogged = false

    /** 壁纸来源配置的惰性读缓存：TTL 内不重读，变更最多滞后一个 TTL。 */
    private var wallpaperSourceCache: String? = null
    private var wallpaperSourceReadAt = 0L

    /** 「跟随壁纸」样式判定的惰性缓存，与来源同 TTL。 */
    private var styleIdCache: Boolean? = null
    private var styleIdReadAt = 0L

    /** 3D 场景种类的惰性缓存：息屏球体按它选贴图，与来源同 TTL。 */
    private var sceneKindCache: Scene3DKind? = null
    private var sceneKindReadAt = 0L

    /** 按来源请求解码的额度：来源变化重置，结构性无源耗尽后不再发请求。 */
    private var wallRequestSource: String? = null
    private var moduleStaticSource = false
    private var wallRequestTries = 0
    private var wallRequestAt = 0L

    private val pose = SailLensMotion.Pose()
    private val backdropPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint()

    @Volatile private var api: XposedInterface? = null
    @Volatile private var photoRenderer: PhotoSceneRenderer? = null
    @Volatile private var sequence: PhotoFrameSequence? = null
    @Volatile private var sequenceStyleId = -1
    @Volatile private var photoFrame: Bitmap? = null
    private val photoValues = PhotoStyleMotion.Values()
    private var revealCache: Bitmap? = null
    private var revealKey: String? = null

    @Volatile private var handPaintSilks: List<HandPaintSilk>? = null
    @Volatile private var handPaintRequested = -1
    /** 实际装载的手绘款号：100=设备当前款，1..9=预置款，-1=未装载。 */
    @Volatile private var handPaintLoadedStyle = -1
    @Volatile private var handPaintRenderer: HandPaintRenderer? = null
    @Volatile private var handPaintSide = 0
    private val handPaintLoading = AtomicBoolean(false)
    private val handPaintPlay = HandPaintTimeline.Play()
    private var drawingSketch: List<HandPaintSilk>? = null
    private var handPaintDoneStyle = -1
    private var handPaintDoneOrigin = Long.MIN_VALUE

    /** 转场期按帧日志：边内 120ms 采样，落位那一帧不受节流，端点才不会被吞。 */
    private fun logLensFrame(edge: TransitionEdge?, t: Float, msg: String) {
        if (edge == null) {
            logThrottled("world-lens", msg)
            return
        }
        if (t < 1f) {
            // 新一圈开头放行端点：否则落位帧只在进程内第一次打出来，后续循环拿不到终点
            if (fastDoneEdge == edge) fastDoneEdge = null
            val now = SystemClock.uptimeMillis()
            val last = fastAt[edge.name]
            if (last != null && now - last < FAST_THROTTLE_MS) return
            fastAt[edge.name] = now
            Lg.i(TAG, "world-lens: $msg")
            return
        }
        if (fastDoneEdge == edge) return
        fastDoneEdge = edge
        Lg.i(TAG, "world-lens: $msg")
    }

    /**
     * 照片款转场按帧日志：八条通道与当帧 t 一起取出，供逐帧比对。
     *
     * 顺序与 `PhotoStyle.SLOT_*` 一致：模糊/旋转/缩放/内容/位移 x/位移 y/视频微秒/照片透明度。
     */
    private fun logPhotoFrame(edge: TransitionEdge?, t: Float, styleId: Int, v: FloatArray) {
        if (v.size < 8) return
        val msg = "edge=$edge t=${"%.3f".format(t)} pid=$styleId " +
            "ph=${"%.2f".format(v[0])}/${"%.2f".format(v[1])}/${"%.2f".format(v[2])}/" +
            "${"%.2f".format(v[3])}/${"%.2f".format(v[4])}/${"%.2f".format(v[5])}/" +
            "${"%.2f".format(v[6])}/${"%.3f".format(v[7])}"
        if (edge == null) {
            logThrottled("world-photo-ch", msg)
            return
        }
        val key = "photo:" + edge.name
        if (t < 1f) {
            // 同上：每圈重新放行端点帧
            if (fastDoneEdge == edge) fastDoneEdge = null
            val now = SystemClock.uptimeMillis()
            val last = fastAt[key]
            if (last != null && now - last < FAST_THROTTLE_MS) return
            fastAt[key] = now
            Lg.i(TAG, "world-photo-ch: $msg")
            return
        }
        if (fastDoneEdge == edge) return
        fastDoneEdge = edge
        Lg.i(TAG, "world-photo-ch: $msg")
    }

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 32) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    /** 绑定框架接口：渲染器取模块 assets 与照片帧序列都要它。 */
    fun bind(api: XposedInterface) {
        this.api = api
    }

    /** 已解码的锁屏静态壁纸；独立锁屏图有效，跟随桌面的旧图在换动态壁纸后作废。 */
    fun wallpaperOrNull(): Bitmap? {
        if (AodImageCache.images.lock.isNotEmpty()) return AodImageCache.bitmap(home = false)
        if (liveLockWallpaper) return null
        if (liveWallpaper && wallpaperFlag == WallpaperManager.FLAG_SYSTEM) return null
        return wallpaper?.takeIf { !it.isRecycled }
    }

    /** 已解码的桌面静态壁纸；桌面为动态壁纸时为 null。 */
    fun homeWallpaperOrNull(): Bitmap? {
        if (AodImageCache.images.home.isNotEmpty()) return AodImageCache.bitmap(home = true)
        if (liveWallpaper) return null
        return homeWallpaper?.takeIf { !it.isRecycled }
    }

    /** 壁纸来源配置：home / home_lock / lock；TTL 内复用，变更最多滞后一个 TTL。 */
    private fun wallpaperSource(): String {
        val now = SystemClock.uptimeMillis()
        val cached = wallpaperSourceCache
        if (cached != null && now - wallpaperSourceReadAt < SOURCE_TTL_MS) return cached
        val a = api ?: return cached ?: Prefs.DEFAULT_AOD_WALLPAPER_SOURCE
        val next = try {
            Prefs.read(a).getString(Prefs.KEY_AOD_WALLPAPER_SOURCE, Prefs.DEFAULT_AOD_WALLPAPER_SOURCE)
        } catch (t: Throwable) {
            null
        } ?: Prefs.DEFAULT_AOD_WALLPAPER_SOURCE
        wallpaperSourceCache = next
        wallpaperSourceReadAt = now
        return next
    }

    /** 桌面 3D 场景种类：息屏球体贴图按它选，TTL 内复用。 */
    private fun scene3dKind(): Scene3DKind {
        val now = SystemClock.uptimeMillis()
        val cached = sceneKindCache
        if (cached != null && now - sceneKindReadAt < SOURCE_TTL_MS) return cached
        val a = api ?: return cached ?: Scene3DKind.CURVE
        val next = try {
            Scene3DKind.of(
                Prefs.read(a).getString(Prefs.KEY_WALLPAPER_3D_SCENE, Prefs.DEFAULT_WALLPAPER_3D_SCENE),
            )
        } catch (t: Throwable) {
            Scene3DKind.CURVE
        }
        sceneKindCache = next
        sceneKindReadAt = now
        return next
    }

    /** 当前样式是否「跟随壁纸」：只有它吃壁纸来源选择，TTL 内复用。 */
    private fun followsWallpaperStyle(): Boolean {
        val now = SystemClock.uptimeMillis()
        val cached = styleIdCache
        if (cached != null && now - styleIdReadAt < SOURCE_TTL_MS) return cached
        val a = api ?: return cached ?: false
        val next = try {
            Prefs.read(a).getString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID) ==
                com.coloros16.liquidglass.ui.aod.AodStyleCatalog.ID_WALLPAPER
        } catch (t: Throwable) {
            false
        }
        styleIdCache = next
        styleIdReadAt = now
        return next
    }

    /**
     * 按壁纸来源取静态壁纸：桌面源只认桌面图，锁屏源认锁屏图。
     *
     * 桌面动态壁纸没有静态桌面图，桌面源返回 null（调用方回落程序化场景）。
     * 「桌面和锁屏」在息屏段取锁屏那张：息屏后紧接着露出的就是锁屏。
     */
    private fun wallpaperForSourceOrNull(): Bitmap? = when (wallpaperSource()) {
        Prefs.AOD_WALLPAPER_SOURCE_HOME -> homeWallpaperOrNull()
        else -> wallpaperOrNull()
    }

    /**
     * 跟随壁纸样式的 AOD 底图：与预览 drawMoonScene 同策略。
     *
     * 桌面源优先模块桌面图，缺失时使用首次同步的桌面图。
     * 锁屏/两者源=锁屏图（缺独立锁屏图回落桌面）。
     * 源图取不到必须返回 null 交给调用方落月球——回落四路策略会命中场景天空，
     * 而场景天空是模块自带的银河素材，与「跟随壁纸」语义相反，且会永久挡住月球。
     */
    fun aodBaseOrNull(useSystemWallpaper: Boolean): Bitmap? {
        if (followsWallpaperStyle()) return wallpaperForSourceOrNull()
        return backdropOrNull(useSystemWallpaper)
    }

    /**
     * 按来源请求静态壁纸解码：绘制侧按需调用，不轮询。
     *
     * 来源变化重置额度；同一来源最多 [WALL_REQUEST_MAX] 次、每次至少间隔
     * [WALL_REQUEST_RETRY_MS]，覆盖进程刚起时壁纸服务未就绪的时序。
     */
    fun requestWallpaperForSource(onReady: () -> Unit) {
        val src = wallpaperSource()
        if (src != wallRequestSource) {
            wallRequestSource = src
            wallRequestTries = 0
            wallRequestAt = 0L
        }
        if (wallRequestTries >= WALL_REQUEST_MAX) return
        val now = SystemClock.uptimeMillis()
        if (wallRequestTries > 0 && now - wallRequestAt < WALL_REQUEST_RETRY_MS) return
        wallRequestAt = now
        wallRequestTries++
        ensureWallpaper(onReady)
        val home = src == Prefs.AOD_WALLPAPER_SOURCE_HOME
        val live = if (home) liveWallpaper else liveLockWallpaper
        moduleStaticSource = AodStaticSource.resolve(AodImageCache.images, home, live) == AodStaticSource.LIVE &&
            Lg.processContext()?.let { AodStageHook.moduleStaticWallpaper(it, home) } == true
    }

    /** 已解码的用户照片；未选或尚未解码时为 null。 */
    fun stylePhotoOrNull(): Bitmap? = AodImageCache.lookup(stylePhotoOrigin)
        ?: stylePhoto?.takeIf { !it.isRecycled && stylePhotoUri == stylePhotoOrigin }

    /** 已解码的相框前景照片；未选或尚未解码时为 null。 */
    fun framePhotoOrNull(): Bitmap? = framePhotoBitmap?.takeIf { !it.isRecycled }

    /** 已解码的模块场景底图；尚未解码或素材缺失时为 null。 */
    fun sceneSkyOrNull(): Bitmap? = sceneSky?.takeIf { !it.isRecycled }

    /**
     * 世界层底图：用户照片 → 系统壁纸（接管开关开才用）→ 模块场景底图 → 无底。
     *
     * 与预览侧共用 [BackdropSourcePolicy] 的优先级，四路逐路对齐、两侧不各写一套。
     * 「跟随壁纸」样式走 [aodBaseOrNull]，不要在这里叠来源分支（两处会漂）。
     */
    fun backdropOrNull(useSystemWallpaper: Boolean): Bitmap? {
        val home = frameEdge?.from == SceneState.HOME
        val selected = if (home) AodImageCache.images.home else AodImageCache.images.lock
        if (AodWallpaperImages.custom(selected)) return AodImageCache.bitmap(home)
        // 边内底图取源态那张：桌面起手用桌面图，其余（息屏/锁屏）用锁屏图。
        val wall = if (home) homeWallpaperOrNull() else wallpaperOrNull()
        return when (
            BackdropSourcePolicy.backdropKind(
                stylePhotoOrNull() != null, useSystemWallpaper, wall != null, sceneSkyOrNull() != null,
            )
        ) {
            BackdropSourcePolicy.Kind.STYLE_PHOTO -> stylePhotoOrNull()
            BackdropSourcePolicy.Kind.SYSTEM_WALLPAPER -> wall
            BackdropSourcePolicy.Kind.SCENE_SKY -> sceneSkyOrNull()
            BackdropSourcePolicy.Kind.NONE -> null
        }
    }

    /**
     * 当前底图来自哪一路：按位图身份判，不按能力位猜。
     *
     * 能力位为真不等于这一路被选中（照片优先于壁纸），故诊断必须回显实际取到的那张。
     */
    fun backdropSourceTag(useSystemWallpaper: Boolean): String =
        sourceTagOf(backdropOrNull(useSystemWallpaper))

    /** 按位图身份回显来源；实际喂给构建的那张必须用它判，不要重取图再判。 */
    fun sourceTagOf(bmp: Bitmap?): String = when {
        bmp == null -> "none"
        bmp === stylePhotoOrNull() -> "photo"
        bmp === sceneSkyOrNull() -> "sky"
        bmp === wallpaperOrNull() -> "wall"
        bmp === homeWallpaperOrNull() -> "wall-home"
        else -> "other"
    }

    /**
     * 底图缺失诊断：区分「解码在途」与「压根没有可用源」。
     *
     * 原文案一律写「未就绪」，把结构性缺失说成时序问题（听起来等等就好，实际永远不会有）。
     */
    fun backdropMissReason(useSystemWallpaper: Boolean): String {
        val wall = wallpaperOrNull()
        val photo = stylePhotoOrNull() != null
        val sky = sceneSkyOrNull() != null
        val loading = decoding.get() || stylePhotoLoading.get() || sceneSkyLoading.get()
        val head = if (loading) "decoding" else "no-source"
        return "$head live=$liveWallpaper id=$wallpaperId photo=$photo sky=$sky " +
            "wall=${wall != null} sys=$useSystemWallpaper skyReq=${sceneSkyLoading.get()}"
    }

    /**
     * 模块场景底图按需解码：一次性后台单飞，就绪回调重绘。
     *
     * 素材在模块 APK 里，宿主 context 取不到，必须走 [HookAssetSource]；
     * 解码失败只记一次诊断，不重试不轮询（素材缺失是结构性问题，重试无用）。
     */
    fun ensureSceneSky(onReady: () -> Unit) {
        if (sceneSkyOrNull() != null) return
        if (!sceneSkyLoading.compareAndSet(false, true)) return
        val a = api ?: run {
            sceneSkyLoading.set(false)
            logThrottled("world-sky-noapi", "框架接口未绑定，场景底图不解码")
            return
        }
        runCatching {
            worker.execute {
                try {
                    val bmp = decodeSceneSky(a)
                    if (bmp != null) {
                        sceneSky = bmp
                        Lg.i(TAG, "world-sky decoded ${bmp.width}x${bmp.height}")
                    } else if (!sceneSkyMissLogged) {
                        sceneSkyMissLogged = true
                        Lg.i(TAG, "world-sky unavailable: 模块素材不可读，第三路底图结构性缺失")
                    }
                } catch (t: Throwable) {
                    logThrottled("world-sky-fail", "场景底图解码失败 ${t.javaClass.simpleName}")
                } finally {
                    sceneSkyLoading.set(false)
                    runCatching { onReady() }
                }
            }
        }.onFailure {
            sceneSkyLoading.set(false)
            logThrottled("world-sky-noworker", "解码任务未入队 ${it.javaClass.simpleName}")
        }
    }

    private fun decodeSceneSky(a: XposedInterface): Bitmap? {
        val assets = HookAssetSource.open(a) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        assets.open(SCENE_SKY_ASSET).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = BackdropSourcePolicy.sampleSizeFor(
                bounds.outWidth, bounds.outHeight, MAX_DECODE_DIM,
            )
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return assets.open(SCENE_SKY_ASSET).use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun releaseSceneSky() {
        val old = sceneSky ?: return
        sceneSky = null
        if (old !== wallpaper && old !== stylePhoto && old !== framePhotoBitmap) {
            runCatching { old.recycle() }
        }
    }

    /**
     * 壁纸源按需刷新：壁纸 id 变了才解码，动态壁纸判不可用。
     *
     * 由挂载/换样式/壁纸变更事件调用，解码在后台单飞，完成回调重绘。
     */
    fun ensureWallpaper(onReady: () -> Unit) {
        AodImageCache.ensure(api, force = refreshImages, ready = onReady)
        refreshImages = false
        val images = AodImageCache.images
        if (images.lock.isNotEmpty() && images.home.isNotEmpty()) return
        val wm = runCatching {
            val ctx = Lg.processContext() ?: return
            WallpaperManager.getInstance(ctx)
        }.getOrNull() ?: return
        val info = runCatching { wm.wallpaperInfo }.getOrNull()
        // 桌面动态壁纸只挡桌面静态图：独立静态锁屏图仍要解出来（锁屏/息屏用它）。
        liveWallpaper = info != null
        val lockId = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
        val homeId = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        val lockFlag = if (lockId > 0) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
        val lockKey = if (lockId > 0) lockId else homeId
        // 切到动态壁纸后旧静态槽必须作废：getter 已有兜底，这里清槽避免后续误用。
        liveLockWallpaper = wm.liveOnLock(lockId, info != null)
        if (liveLockWallpaper || lockKey != wallpaperId || lockFlag != wallpaperFlag) {
            wallpaper = null
            wallpaperId = -1
            wallpaperFlag = 0
        }
        if (info != null || homeId != homeWallpaperId) {
            homeWallpaper = null
            homeWallpaperId = -1
        }
        // 桌面动态壁纸时只有「独立静态锁屏图」可解；未分设锁屏图就没有静态源。
        val needLock = AodStaticSource.resolve(images, false, liveLockWallpaper) == AodStaticSource.SYSTEM &&
            lockKey > 0 && (info == null || lockId > 0) && wallpaper == null
        val needHome = AodStaticSource.resolve(images, true, liveWallpaper) == AodStaticSource.SYSTEM &&
            homeId > 0 && homeWallpaper == null
        if (!needLock && !needHome) return
        if (!decoding.compareAndSet(false, true)) return
        val generation = wallpaperGeneration
        runCatching {
            worker.execute {
                fun load(flag: Int) = runCatching { decode(wm, flag) }.onFailure {
                    Lg.w(TAG, "world-wallpaper decode error ${it.javaClass.simpleName}")
                }.getOrNull()
                val homeBmp = if (needHome) load(WallpaperManager.FLAG_SYSTEM) else null
                val bmp = when {
                    !needLock || generation != wallpaperGeneration -> null
                    lockFlag == WallpaperManager.FLAG_SYSTEM && homeBmp != null -> homeBmp
                    else -> load(lockFlag)
                }
                // 主线程核对代次后一起发布，防止变更通知夹在检查与写槽之间。
                main.post {
                    decoding.set(false)
                    if (generation != wallpaperGeneration || images != AodImageCache.images) {
                        AodStageHook.anyLayer()?.let { layer -> ensureWallpaper { layer.postInvalidate() } }
                        return@post
                    }
                    if (homeBmp != null) {
                        homeWallpaper = homeBmp
                        homeWallpaperId = homeId
                        Lg.i(TAG, "world-home-wallpaper decoded ${homeBmp.width}x${homeBmp.height} id=$homeId")
                    }
                    if (bmp != null) {
                        wallpaper = bmp
                        wallpaperId = lockKey
                        wallpaperFlag = lockFlag
                        Lg.i(TAG, "world-wallpaper decoded ${bmp.width}x${bmp.height} id=$lockKey flag=$lockFlag")
                    } else if (needLock && !decodeMissLogged) {
                        decodeMissLogged = true
                        Lg.i(TAG, "world-wallpaper decode failed id=$lockKey")
                    }
                    runCatching { onReady() }
                }
            }
        }.onFailure {
            decoding.set(false)
            logThrottled("world-wallpaper-noworker", "解码任务未入队 ${it.javaClass.simpleName}")
        }
    }

    private fun decode(wm: WallpaperManager, flag: Int = WallpaperManager.FLAG_SYSTEM): Bitmap? {
        val pfd = runCatching { wm.getWallpaperFile(flag) }.getOrNull()
        if (pfd == null) return decodeDrawable(wm, flag)
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            pfd.dup().use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, bounds) }
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (maxOf(w, h) / sample > MAX_DECODE_DIM) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            pfd.dup().use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, opts) }
                ?: decodeDrawable(wm, flag)
        } finally {
            runCatching { pfd.close() }
        }
    }

    /**
     * 无壁纸文件时的兜底：把壁纸 Drawable 画进位图。
     *
     * ColorOS 默认壁纸走 ImageWallpaper 且 `wallpaperFile=` 为空，
     * `getWallpaperFile` 返回 null，只有 Drawable 通道拿得到像素（与预览侧同一取法）。
     */
    private fun decodeDrawable(wm: WallpaperManager, flag: Int = WallpaperManager.FLAG_SYSTEM): Bitmap? {
        val drawable = runCatching { wm.getDrawable(flag) }.getOrNull() ?: run {
            logThrottled("world-wallpaper-nodrawable", "壁纸文件与 Drawable 都取不到")
            return null
        }
        val sw = drawable.intrinsicWidth.takeIf { it > 0 } ?: return null
        val sh = drawable.intrinsicHeight.takeIf { it > 0 } ?: return null
        val scale = MAX_DECODE_DIM.toFloat() / maxOf(sw, sh)
        val tw = if (scale < 1f) (sw * scale).toInt().coerceAtLeast(1) else sw
        val th = if (scale < 1f) (sh * scale).toInt().coerceAtLeast(1) else sh
        return runCatching {
            Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888).also { bmp ->
                drawable.setBounds(0, 0, tw, th)
                drawable.draw(Canvas(bmp))
            }
        }.getOrNull()
    }

    /**
     * 用户照片按需解码：URI 变了才解，后台单飞，完成回调重绘。
     *
     * 空 URI 立即清位图（取消选照片要马上生效）；解码失败按退避重试而不是锁死 ——
     * 提供方是模块 App 进程，App 被强停时读不到，等它起来后应能自行恢复。
     */
    fun ensureStylePhoto(uri: String, onReady: () -> Unit) {
        if (AodImageCache.contains(uri)) {
            if (stylePhotoOrigin != uri || stylePhotoUri != RETRY_PENDING) {
                stylePhotoLoading.invalidate()
                stylePhotoFails = 0
                stylePhotoRetryAt = 0L
            }
            stylePhotoOrigin = uri
            stylePhotoUri = RETRY_PENDING
            if (stylePhoto != null) releaseStylePhoto()
            return
        }
        if (uri == stylePhotoUri) return
        if (uri != stylePhotoOrigin) {
            stylePhotoLoading.invalidate()
            releaseStylePhoto()
            stylePhotoOrigin = uri
            stylePhotoFails = 0
            stylePhotoRetryAt = 0L
        }
        val now = SystemClock.uptimeMillis()
        if (now < stylePhotoRetryAt) {
            logThrottled("world-stylephoto-wait", "用户照片解码退避中，剩余 ${stylePhotoRetryAt - now}ms（已失败 ${stylePhotoFails} 次）")
            return
        }
        stylePhotoUri = uri
        if (!BackdropSourcePolicy.needsDecode(uri)) {
            releaseStylePhoto()
            logThrottled("world-stylephoto-clear", "未选用户照片，底图回系统壁纸")
            runCatching { onReady() }
            return
        }
        decodeUserPhoto(uri, "stylephoto", stylePhotoLoading, onReady, { bmp ->
            if (uri != stylePhotoOrigin || AodImageCache.contains(uri)) return@decodeUserPhoto
            releaseStylePhoto()
            stylePhoto = bmp
            stylePhotoFails = 0
            stylePhotoRetryAt = 0L
        }) {
            stylePhotoFails += 1
            val wait = RetryBackoff.delayMs(stylePhotoFails)
            stylePhotoRetryAt = SystemClock.uptimeMillis() + wait
            stylePhotoUri = RETRY_PENDING
            logThrottled("world-stylephoto-retry", "用户照片解码失败 ${stylePhotoFails} 次，${wait}ms 后重试")
        }
    }

    /** 相框前景照片按需解码：与用户照片同一解码件，各自单飞互不阻塞。 */
    fun ensureFramePhoto(uri: String, onReady: () -> Unit) {
        if (uri == framePhotoUri) return
        if (uri != framePhotoOrigin) {
            framePhotoLoading.invalidate()
            releaseFramePhoto()
            framePhotoOrigin = uri
            framePhotoFails = 0
            framePhotoRetryAt = 0L
        }
        val nowFrame = SystemClock.uptimeMillis()
        if (nowFrame < framePhotoRetryAt) {
            logThrottled("world-framephoto-wait", "相框照片解码退避中，剩余 ${framePhotoRetryAt - nowFrame}ms（已失败 ${framePhotoFails} 次）")
            return
        }
        framePhotoUri = uri
        if (!BackdropSourcePolicy.needsDecode(uri)) {
            releaseFramePhoto()
            logThrottled("world-framephoto-clear", "未选相框照片，相框回退单照片")
            runCatching { onReady() }
            return
        }
        decodeUserPhoto(uri, "framephoto", framePhotoLoading, onReady, { bmp ->
            releaseFramePhoto()
            framePhotoBitmap = bmp
            framePhotoFails = 0
            framePhotoRetryAt = 0L
        }) {
            framePhotoFails += 1
            val wait = RetryBackoff.delayMs(framePhotoFails)
            framePhotoRetryAt = SystemClock.uptimeMillis() + wait
            framePhotoUri = RETRY_PENDING
            logThrottled("world-framephoto-retry", "相框照片解码失败 ${framePhotoFails} 次，${wait}ms 后重试")
        }
    }

    /**
     * SAF 内容 URI 解码：scheme 白名单 → 边界探测 → 采样解码，全程后台。
     *
     * 宿主进程读用户授予的持久 URI 权限；读不到交 [onFail] 由调用方退避重试。
     */
    private fun decodeUserPhoto(
        uri: String,
        label: String,
        loading: AodPhotoRequests,
        onReady: () -> Unit,
        accept: (Bitmap) -> Unit,
        onFail: () -> Unit = NOOP,
    ) {
        loading.submit { ticket ->
            runCatching {
                photoWorker.execute {
                    val bmp = runCatching {
                        val ctx = checkNotNull(Lg.processContext())
                        decodeContentUri(ctx, uri, label)
                    }.onFailure {
                        logThrottled("world-$label-fail", "解码失败 ${it.javaClass.simpleName}")
                    }.getOrNull()
                    main.post {
                        loading.complete(ticket) {
                            if (bmp != null) {
                                accept(bmp)
                                Lg.i(TAG, "world-$label decoded ${bmp.width}x${bmp.height}")
                            } else {
                                onFail()
                            }
                            runCatching { onReady() }
                        }
                    }
                }
            }.onFailure {
                logThrottled("world-$label-noworker", "解码任务未入队 ${it.javaClass.simpleName}")
                loading.complete(ticket) {
                    onFail()
                    runCatching { onReady() }
                }
            }
        }
    }

    private fun decodeContentUri(ctx: android.content.Context, uri: String, label: String): Bitmap? {
        val parsed = runCatching { android.net.Uri.parse(uri) }.getOrNull() ?: return null
        if (!BackdropSourcePolicy.schemeAllowed(parsed.scheme)) {
            logThrottled("world-$label-scheme", "scheme 不在白名单 ${parsed.scheme}")
            return null
        }
        val resolver = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            logThrottled("world-$label-nobounds", "尺寸探测失败，可能无 URI 读权限")
            return null
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = BackdropSourcePolicy.sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_DECODE_DIM)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun releaseStylePhoto() {
        val old = stylePhoto ?: return
        stylePhoto = null
        if (old !== wallpaper && old !== framePhotoBitmap && old !== sceneSky) {
            runCatching { old.recycle() }
        }
    }

    private fun releaseFramePhoto() {
        val old = framePhotoBitmap ?: return
        framePhotoBitmap = null
        photoRenderer?.forgetPair()
        if (old !== wallpaper && old !== stylePhoto && old !== sceneSky) {
            runCatching { old.recycle() }
        }
    }

    /**
     * 画息屏月球：黑底 + 贴图球，机位/光照与壁纸 AOD 帧同源。
     *
     * 贴图在模块 assets 里，宿主 context 取不到，构造时换模块 assets。
     */
    fun drawMoon(
        canvas: Canvas,
        width: Float,
        height: Float,
        aodAlpha: Float,
        dim: Float,
        state: SceneState = SceneState.AOD,
        edge: TransitionEdge? = null,
        t: Float = 0f,
        lockIndex: Int = 0,
        homeIndex: Int = 0,
        track: MoonSceneHandoff.Track = MoonSceneHandoff.Track(),
        superScene: Scene3DKind? = null,
    ): Boolean {
        if (width <= 0f || height <= 0f) return false
        if (edge == null && state != SceneState.AOD) return false
        val sceneSource = superScene ?: scene3dKind()
        val today = LocalDate.now()
        if (today != moonLightDay || sceneSource != lightKind) {
            moonLightDay = today
            lightKind = sceneSource
            if (AodBodyScene.bodyOf(sceneSource) == Scene3DKind.MOON) {
                MoonScenePhrase.phaseLightDirection(LunarDate.dayOf(today), moonLight)
            } else AodBodyScene.planetLight(moonLight)
        }
        if (edge == null) track.reset()
        else if (!track.update(edge, t, aodAlpha, lockIndex, homeIndex, moonLight)) return false
        val a = if (edge == null) aodAlpha.coerceIn(0f, 1f) else track.alpha
        if (a <= 0.002f) return true
        val ctx = Lg.processContext() ?: run {
            logThrottled("moon-noctx", "进程 context 为空，月球世界层不画")
            return false
        }
        val kind = AodBodyScene.bodyOf(sceneSource) ?: sceneSource
        val painter = superPainter ?: SuperScenePainter(assetContext(ctx)).also { superPainter = it }
        val moonHandoff = track.frame
        val center: FloatArray
        val fov: Float
        val light: FloatArray
        if (edge != null) {
            MoonSceneLanding.moonRotation(moonHandoff.pose.euler, moonRot)
            center = moonHandoff.pose.pos
            fov = moonHandoff.fovDeg
            light = moonHandoff.pose.light
        } else {
            MoonSceneLanding.moonRotation(MoonSceneCamera.START_MOON_EULER, moonRot)
            center = moonRest
            fov = MoonSceneCamera.FOV_AOD
            light = moonLight
        }
        // 黑底与球体共用一次淡出，避免同一像素二次混合。
        val group = if (a < 0.999f) canvas.saveLayerAlpha(0f, 0f, width, height, (255f * a).toInt()) else -1
        moonBasePaint.style = Paint.Style.FILL
        moonBasePaint.shader = null
        moonBasePaint.color = Color.BLACK
        canvas.drawRect(0f, 0f, width, height, moonBasePaint)
        // 防烧屏：只平移月面球体，黑底铺满不动；权重随息屏占比渐变，边首尾不跳。
        val drift = AodDrift.offsetY(SystemClock.uptimeMillis()) *
            AodClockEntry.weightOf(edge, t, state)
        val save = canvas.save()
        canvas.translate(0f, drift * height)
        val texture = painter.draw(
            canvas, kind, width, height, center, fov, moonRot, light,
            com.coloros16.liquidglass.engine.SceneTimeline.uOf(edge, t, state),
        )
        canvas.restoreToCount(save)
        if (group >= 0) canvas.restoreToCount(group)
        val d = dim.coerceIn(0f, 1f)
        // 球体「画了但看不见」需能从日志分辨：a/dim/机位/drift/场景一并落出来。
        logThrottled(
            "moon-draw",
            "scene=${kind.id.ifEmpty { "curve" }} a=${"%.2f".format(a)} dim=${"%.2f".format(d)} " +
                "cy=${"%.3f".format(center[1])} z=${"%.2f".format(center[2])} fov=${"%.0f".format(fov)} " +
                "drift=${"%.1f".format(drift * height)} size=${width.toInt()}x${height.toInt()} " +
                "state=$state edge=$edge texture=$texture",
        )
        // 球体是内容（与自绘钟同级），不吃整屏壁纸压暗：息屏静止 dim=0.62 时球面
        // 只剩灰度 13~21，与黑底不可分（真机实测）；黑底本身已是纯黑，压暗无意义。
        return true
    }

    /**
     * 跟随壁纸样式的息屏底图：有静态壁纸就铺壁纸，没有才回落程序化月球。
     *
     * 静态壁纸与锁屏壁纸同一张时，唤醒的镜片扩张落点与系统锁屏底图连续，不硬切；
     * 桌面为动态壁纸且无静态源时，月球是「跟随壁纸」的既定近似。
     */
    fun drawWallpaperOrMoon(
        canvas: Canvas,
        width: Float,
        height: Float,
        aodAlpha: Float,
        dim: Float,
        wallpaperScale: Float,
        state: SceneState = SceneState.AOD,
        edge: TransitionEdge? = null,
        t: Float = 0f,
        lockIndex: Int = 0,
        homeIndex: Int = 0,
        track: MoonSceneHandoff.Track = MoonSceneHandoff.Track(),
        useSystemWallpaper: Boolean = true,
        onWallpaperReady: () -> Unit = NOOP,
    ): Boolean {
        if (width <= 0f || height <= 0f) return false
        // 与月球分支同门：静止的锁屏/桌面不画息屏底图，只有息屏静止或边内才铺。
        if (edge == null && state != SceneState.AOD) return false
        val wall = aodBaseOrNull(useSystemWallpaper)
        if (wall == null) {
            requestWallpaperForSource(onWallpaperReady)
            val home = wallpaperSource() == Prefs.AOD_WALLPAPER_SOURCE_HOME
            val live = if (home) liveWallpaper else liveLockWallpaper
            val source = AodStaticSource.resolve(AodImageCache.images, home, live, moduleStaticSource)
            if (source != AodStaticSource.LIVE) {
                track.reset()
                logThrottled("world-static-pending", "静态底图未就绪 home=$home source=$source")
                return false
            }
            return drawMoon(
                canvas, width, height, aodAlpha, dim,
                state = state, edge = edge, t = t, lockIndex = lockIndex, homeIndex = homeIndex, track = track,
            )
        }
        track.reset()
        val a = aodAlpha.coerceIn(0f, 1f)
        if (a <= 0.002f) return true
        val save = if (a < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, width, height, (a * 255f).toInt())
        } else {
            -1
        }
        drawBackdrop(canvas, width, height, wall, wallpaperScale, crossfade = false)
        dimPaint.style = Paint.Style.FILL
        dimPaint.shader = null
        dimPaint.color = Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        canvas.drawRect(0f, 0f, width, height, dimPaint)
        if (save >= 0) canvas.restoreToCount(save)
        val src = when {
            wall === stylePhotoOrNull() -> "photo"
            wall === wallpaperOrNull() -> "wall"
            else -> "wall-home"
        }
        logThrottled(
            "moon-wall-base",
            "src=$src cfg=${wallpaperSource()} a=${"%.2f".format(a)} dim=${"%.2f".format(dim)} " +
                "zoom=${"%.3f".format(wallpaperScale)} bmp=${wall.width}x${wall.height}",
        )
        return true
    }

    /**
     * 画世界层：只有镜片类样式有实现，其余样式返回 false 交回上层。
     *
     * [edge] 为空表示静止态；[spinDeg] 为息屏自转角，由调用方按动态开关给。
     */
    private const val SOURCE_TTL_MS = 500L
    private const val OFFSET_TTL_MS = 500L
    private val elementOffsetCache = HashMap<String, Triple<String, Long, ElementOffset>>()

    /**
     * 边内镜片偏移：息屏端取编辑器写入值，其余态归零（镜片只存在于息屏世界）。
     *
     * 端点必须与静止帧相等：只读息屏键会在边末留一段残余位移，
     * 展开落点与预览（按 [ElementOffsetTimeline] 过渡到 0）不一致。
     */
    private fun lensElementOffsetAt(edge: TransitionEdge?, t: Float): ElementOffset =
        ElementOffsetTimeline.along(edge, t, SceneState.AOD) { state ->
            if (state == SceneState.AOD) lensElementOffset() else ElementOffset.ZERO
        }

    /** 手绘笔迹的边内偏移：与镜片同口径，息屏端取编辑器值，其余态归零。 */
    private fun paintElementOffsetAt(edge: TransitionEdge?, t: Float): ElementOffset =
        ElementOffsetTimeline.along(edge, t, SceneState.AOD) { state ->
            if (state == SceneState.AOD) aodElementOffset(ElementLayout.PAINT) else ElementOffset.ZERO
        }

    /** 照片内容窗口的边内偏移：同上，息屏端取编辑器值，其余态归零。 */
    private fun photoElementOffsetAt(edge: TransitionEdge?, t: Float): ElementOffset =
        ElementOffsetTimeline.along(edge, t, SceneState.AOD) { state ->
            if (state == SceneState.AOD) aodElementOffset(ElementLayout.PHOTO) else ElementOffset.ZERO
        }

    /** 启航圆球的元素偏移（局部编辑器写入）：静态配置，重绘时惰性读。 */
    private fun lensElementOffset(): ElementOffset = aodElementOffset(ElementLayout.LENS)

    /** 息屏面某元素的偏移：按样式 id 分键，带 TTL 惰性缓存，避免逐帧跨进程读。 */
    private fun aodElementOffset(elementId: String): ElementOffset {
        val a = api ?: return ElementOffset.ZERO
        val now = SystemClock.uptimeMillis()
        val styleId = try {
            Prefs.read(a).getString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID)
                ?: Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        } catch (t: Throwable) {
            Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
        }
        val cached = elementOffsetCache[elementId]
        if (cached != null && cached.first == styleId && now - cached.second < OFFSET_TTL_MS) {
            return cached.third
        }
        val off = try {
            ElementOffsetStore.read(Prefs.read(a), EditSurface.AOD, styleId, elementId)
        } catch (t: Throwable) {
            ElementOffset.ZERO
        }
        elementOffsetCache[elementId] = Triple(styleId, now, off)
        return off
    }

    fun drawLens(
        canvas: Canvas,
        width: Float,
        height: Float,
        spec: AodSceneSpec,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        dim: Float,
        aodAlpha: Float,
        fade: ExitFadeState,
        spinDeg: Float,
        allowDynamic: Boolean,
        colorMix: Float,
        wallpaperScale: Float = 1f,
        useSystemWallpaper: Boolean = true,
        onBackdrop: () -> Unit = NOOP,
    ): Boolean {
        if (!spec.lens) return false
        if (width <= 0f || height <= 0f) return false
        frameEdge = edge
        frameT = t
        val ctx = Lg.processContext() ?: run {
            logThrottled("world-noctx", "进程 context 为空，世界层不画")
            return false
        }
        val r = renderer ?: runCatching { AodLensRenderer(assetContext(ctx)) }
            .getOrNull()?.also { renderer = it }
        if (r == null) {
            logThrottled("world-norenderer", "镜片渲染器创建失败")
            return false
        }
        val coverAspect = width / height
        val bmp = backdropOrNull(useSystemWallpaper)
        if (bmp != null && (bmp !== sourceKey || kotlin.math.abs(coverAspect - this.coverAspect) > 1e-4f)) {
            sourceKey = bmp
            this.coverAspect = coverAspect
            runCatching { r.setSource(bmp, coverAspect) }
        }
        if (bmp == null) {
            logThrottled(
                "world-nosource",
                "世界层无底图，不画 " + backdropMissReason(useSystemWallpaper),
            )
            return false
        }
        // 息屏边的整屏底是交接后真实可见的那张（系统壁纸），拿镜片源铺底会让照片
        // 顶替壁纸出现在锁屏/桌面上；壁纸取不到（动态壁纸）才退回镜片源。
        // 锁屏↔桌面边不动：那条边的整屏轻模糊用的是镜片源自己的软底图，换底会两图叠错。
        val aodEdge = edge == TransitionEdge.AOD_TO_LOCK || edge == TransitionEdge.AOD_TO_HOME ||
            edge == TransitionEdge.LOCK_TO_AOD || edge == TransitionEdge.HOME_TO_AOD
        val wallpaperBase = if (aodEdge) {
            if (edge?.from == SceneState.HOME) homeWallpaperOrNull() else wallpaperOrNull()
        } else {
            null
        }
        val base = wallpaperBase ?: bmp

        val anchor = spec.contentAnchor
        val center = WorldCenterPolicy.lensCenter(anchor)
        val lensOffset = lensElementOffsetAt(edge, t)
        val aodX = center.first + lensOffset.dx
        val aodY = center.second + lensOffset.dy +
            AodDrift.offsetY(SystemClock.uptimeMillis()) * AodClockEntry.weightOf(edge, t, state)
        val expanded = SailLensMotion.expandedScale(height / width)
        if (edge != null) {
            SailLensMotion.sample(edge, t, aodX, aodY, expanded, pose, spinDeg = spinDeg)
        } else {
            SailLensMotion.sampleStatic(state, aodX, aodY, expanded, pose)
            if (state == SceneState.AOD && allowDynamic) pose.angleDeg = spinDeg
        }

        val a = SailLensMotion.wallpaperVisibility(edge, t, aodAlpha).coerceIn(0f, 1f)
        // 退出息屏整幅一起淡：只淡镜片时底图与压暗仍在，撤层那一帧整屏亮度硬切。
        val fadeWhole = edge == TransitionEdge.AOD_TO_LOCK || edge == TransitionEdge.AOD_TO_HOME
        val shown = if (fadeWhole) {
            slewExitFade(fade, edge, a)
        } else {
            fade.reset()
            a
        }
        val whole = if (fadeWhole && shown < 0.999f) {
            canvas.saveLayerAlpha(0f, 0f, width, height, (shown * 255f).toInt())
        } else {
            -1
        }
        if (fadeWhole && shown < 0.999f) {
            Lg.i(
                TAG,
                "world-exit-fade: edge=$edge t=${"%.3f".format(t)} " +
                    "target=${"%.2f".format(a)} shown=${"%.2f".format(shown)}",
            )
        }
        // 目标还在动就不能停：首帧恰好吃上目标时若立刻收帧，泵下一次写是上百毫秒后。
        val targetMoved = kotlin.math.abs(a - fade.prevTarget) > 0.001f
        fade.prevTarget = a
        fade.calm = if (targetMoved || kotlin.math.abs(shown - a) > 0.004f) 0 else fade.calm + 1
        fade.active = fadeWhole && shown > 0.002f && shown < 0.999f && fade.calm < 3
        drawBackdrop(canvas, width, height, base, wallpaperScale)
        onBackdrop()
        drawBlurClear(canvas, width, height, r, edge, t, wallpaperScale)
        dimPaint.style = Paint.Style.FILL
        dimPaint.shader = null
        dimPaint.color = Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        canvas.drawRect(0f, 0f, width, height, dimPaint)

        // 整幅淡出的边已在上面套过同一层 alpha，镜片不再二次衰减。
        val lensAlpha = if (fadeWhole) 1f else a
        if (lensAlpha > 0.002f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, width, height, (lensAlpha * 255f).toInt())
            dimPaint.color = Color.BLACK
            canvas.drawRect(0f, 0f, width, height, dimPaint)
            runCatching {
                val alignment = SailLensMotion.wallpaperAlignment(edge, t)
                SailLensMotion.alignWallpaperPose(pose, edge, alignment)
                pose.distortion = SailLensMotion.transitionDistortion(edge, pose.scale, pose.distortion)
                pose.blur = SailLensMotion.lensBlur(edge, t, pose.blur)
                if (edge != null) pose.angleDeg = SailLensMotion.wallpaperAngle(edge, t, spinDeg)
                r.draw(
                    canvas, width, height, pose,
                    SailLensMotion.wallpaperSampleZoom(pose.scale, wallpaperScale, alignment),
                    colorMix = colorMix * (1f - alignment),
                )
                dimPaint.color = Color.argb(
                    (dim.coerceIn(0f, 1f) * SailLensMotion.lensDimFactor(edge, t) * 255f).toInt(),
                    2, 4, 10,
                )
                canvas.drawRect(0f, 0f, width, height, dimPaint)
            }.onFailure {
                logThrottled("world-draw-fail", "镜片绘制失败 ${it.javaClass.simpleName}")
            }
            if (layer >= 0) canvas.restoreToCount(layer)
        }
        if (whole >= 0) canvas.restoreToCount(whole)
        logLensFrame(
            edge, t,
            "state=$state edge=$edge t=${"%.3f".format(t)} scale=${"%.3f".format(pose.scale)} " +
                "blur=${"%.1f".format(pose.blur)} aod=${"%.2f".format(a)} " +
                "dim=${"%.3f".format(dim)} ldf=${"%.2f".format(SailLensMotion.lensDimFactor(edge, t))} " +
                "cx=${"%.3f".format(aodX)} cy=${"%.3f".format(aodY)} " +
                "spin=${"%.1f".format(spinDeg)} base=${if (wallpaperBase == null) "lens" else "wall"} " +
                "dyn=$allowDynamic fade=${"%.2f".format(shown)}",
        )
        return true
    }

    /**
     * 退出淡出 alpha 按真实帧间隔追赶目标：进度泵跳过窗口时平台仍逐帧出中间级。
     */
    private fun slewExitFade(fade: ExitFadeState, edge: TransitionEdge?, target: Float): Float {
        if (edge == null) {
            fade.edge = null
            fade.atMs = 0L
            return target
        }
        val now = SystemClock.uptimeMillis()
        val dt = (now - fade.atMs).toFloat()
        if (fade.edge != edge || fade.atMs == 0L || dt > FADE_SLEW_IDLE_MS) {
            fade.edge = edge
            fade.alpha = 1f
            fade.prevTarget = 1f
            fade.calm = 0
        } else {
            fade.alpha = FadeSlew.step(fade.alpha, target, dt)
        }
        fade.atMs = now
        return fade.alpha
    }

    /** 渲染器构造期读 `context.assets` 取装饰层，宿主 context 无本模块素材故换模块 assets。 */
    private fun assetContext(ctx: android.content.Context): android.content.Context {
        val a = api ?: return ctx
        return runCatching { HookAssetSource.wrap(ctx, a) }.getOrDefault(ctx)
    }

    /**
     * 锁屏↔桌面整屏轻模糊转清晰：画在锐利底图之后、压暗之前，两者被同等压暗。
     *
     * 与预览侧同一曲线同一顺序；预模糊图未就绪时跳过并记诊断。
     */
    private fun drawBlurClear(
        canvas: Canvas,
        width: Float,
        height: Float,
        r: AodLensRenderer,
        edge: TransitionEdge?,
        t: Float,
        wallpaperScale: Float,
    ) {
        val a = SailLensMotion.wallpaperBlur(
            edge, t, SailLensMotion.blurClearAlpha(edge, t),
        )
        if (a <= 0.002f) {
            logThrottled("world-blurclear-off", "轻模糊不参与 edge=$edge a=${"%.3f".format(a)}")
            return
        }
        if (!r.hasSoftBackdrop()) {
            logThrottled("world-blurclear-nosoft", "预模糊底图未就绪 edge=$edge a=${"%.3f".format(a)}")
            return
        }
        r.drawSoftBackdrop(canvas, width, height, a, wallpaperScale)
        logThrottled(
            "world-blurclear",
            "edge=$edge t=${"%.3f".format(t)} a=${"%.3f".format(a)} zoom=${"%.3f".format(wallpaperScale)}",
        )
    }

    /** 壁纸按 cover 同框铺满，与预览侧同一口径。 */
    private fun drawBackdrop(
        canvas: Canvas,
        width: Float,
        height: Float,
        bmp: Bitmap,
        zoom: Float = 1f,
        crossfade: Boolean = true,
    ) {
        val box = BackdropFit.coverRect(width, height, bmp.width, bmp.height, zoom) ?: run {
            logThrottled("world-backdrop-nofit", "底图框为空 zoom=$zoom view=${width}x${height} bmp=${bmp.width}x${bmp.height}")
            return
        }
        logThrottled(
            "world-backdrop",
            "dst=${"%.1f".format(box[0])},${"%.1f".format(box[1])},${"%.1f".format(box[2])},${"%.1f".format(box[3])} " +
                "zoom=$zoom view=${"%.0f".format(width)}x${"%.0f".format(height)} bmp=${bmp.width}x${bmp.height}",
        )
        backdropPaint.shader = null
        backdropPaint.color = Color.WHITE
        backdropPaint.alpha = 255
        canvas.drawBitmap(
            bmp, null,
            android.graphics.RectF(box[0], box[1], box[2], box[3]),
            backdropPaint,
        )
        if (crossfade) drawTargetWallpaper(canvas, width, height, bmp, zoom)
    }

    /**
     * 目标态壁纸按目标层可见度叠上来：锁屏与桌面是两张图时，边内才有正确的交叉淡出。
     *
     * 与预览侧同一口径：目标取 edge.to 对应的那张，透明度取目标内容层同一条曲线。
     */
    private fun drawTargetWallpaper(canvas: Canvas, width: Float, height: Float, base: Bitmap, zoom: Float) {
        val edge = frameEdge ?: return
        val target = when (edge.to) {
            SceneState.HOME -> homeWallpaperOrNull() ?: return
            SceneState.LOCK, SceneState.AOD -> wallpaperOrNull() ?: return
        }
        if (target === base || target.isRecycled) return
        SystemSceneMotion.sample(edge, frameT, crossfadeLayers)
        val alpha = when (edge.to) {
            SceneState.HOME -> crossfadeLayers.homeAlpha
            SceneState.LOCK -> crossfadeLayers.lockAlpha
            SceneState.AOD -> crossfadeLayers.aodAlpha
        }.coerceIn(0f, 1f)
        if (alpha <= 0.002f) return
        val box = BackdropFit.coverRect(width, height, target.width, target.height, zoom) ?: return
        backdropPaint.shader = null
        backdropPaint.color = Color.WHITE
        backdropPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        canvas.drawBitmap(target, null, android.graphics.RectF(box[0], box[1], box[2], box[3]), backdropPaint)
        backdropPaint.alpha = 255
    }

    /**
     * 只画壁纸底 + 压暗：给自身不画底的世界层分支用（手绘）。
     *
     * 壁纸源未就绪时只画压暗返回 false，调用方据此知道底没画上。
     * 缩放取系统分层真值，与预览侧 cover 折算同一口径。
     */
    fun drawWallpaperBase(
        canvas: Canvas,
        width: Float,
        height: Float,
        dim: Float,
        wallpaperScale: Float,
        useSystemWallpaper: Boolean = true,
        onBackdrop: () -> Unit = NOOP,
    ): Boolean {
        if (width <= 0f || height <= 0f) return false
        val bmp = backdropOrNull(useSystemWallpaper)
        if (bmp != null) {
            drawBackdrop(canvas, width, height, bmp, wallpaperScale)
            onBackdrop()
        } else logThrottled(
            "world-base-nosource",
            "无底图，只画压暗 " + backdropMissReason(useSystemWallpaper),
        )
        dimPaint.style = Paint.Style.FILL
        dimPaint.shader = null
        dimPaint.color = Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        canvas.drawRect(0f, 0f, width, height, dimPaint)
        return bmp != null
    }

    /**
     * 全景息屏底图：锁屏壁纸 cover 铺满后整体压暗，不掺用户照片/场景底图。
     *
     * 与预览侧 FULL 底图同口径；取不到静态壁纸时只铺压暗并留诊断。
     * 返回是否取到壁纸，供调用方区分「黑底压暗」与「壁纸压暗」。
     */
    fun drawFullWallpaperBase(
        canvas: Canvas,
        width: Float,
        height: Float,
        dim: Float,
        wallpaperScale: Float,
    ): Boolean {
        if (width <= 0f || height <= 0f) return false
        val bmp = wallpaperOrNull()
        val src = if (bmp == null) "none" else "wall"
        if (bmp != null) {
            drawBackdrop(canvas, width, height, bmp, wallpaperScale, crossfade = false)
        } else {
            logThrottled("world-base-full-nosource", "无静态壁纸，只铺压暗 " + backdropMissReason(false))
        }
        dimPaint.style = Paint.Style.FILL
        dimPaint.shader = null
        dimPaint.color = Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        canvas.drawRect(0f, 0f, width, height, dimPaint)
        logThrottled(
            "world-base-full",
            "src=$src zoom=${"%.3f".format(wallpaperScale)} dim=${"%.2f".format(dim)} " +
                "view=${"%.0f".format(width)}x${"%.0f".format(height)} " +
                "bmp=${if (bmp != null) "${bmp.width}x${bmp.height}" else "-"}",
        )
        return bmp != null
    }

    /**
     * 画人像绘影世界：用户照片整屏 cover 当画布，自身叠压暗。
     *
     * 官方画布由外部应用烘焙，这里按用户照片 cover 铺满；无底图时铺基色，
     * 与预览「基色 + 压暗」同口径。返回 true 让几何遮罩与整屏压暗让位。
     */
    fun drawPortrait(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        dim: Float,
        useSystemWallpaper: Boolean = true,
        onBackdrop: () -> Unit = NOOP,
    ): Boolean {
        if (width <= 0f || height <= 0f) return false
        frameEdge = edge
        frameT = t
        val bmp = backdropOrNull(useSystemWallpaper)
        val scale = portraitScale(edge, t, state)
        if (bmp != null) {
            drawBackdrop(canvas, width, height, bmp, scale)
        } else {
            backdropPaint.shader = null
            backdropPaint.color = PORTRAIT_BASE_COLOR
            backdropPaint.alpha = 255
            canvas.drawRect(0f, 0f, width, height, backdropPaint)
            logThrottled(
                "world-portrait-nosource",
                "人像无底图，铺基色 " + backdropMissReason(useSystemWallpaper),
            )
        }
        onBackdrop()
        dimPaint.style = Paint.Style.FILL
        dimPaint.shader = null
        dimPaint.color = Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        canvas.drawRect(0f, 0f, width, height, dimPaint)
        logPortraitFrame(edge, t, scale, dim, state, if (bmp != null) "photo" else "base")
        return true
    }

    /** 人像逐帧通道：边内 120ms、落位帧免节流，供逐帧核对缩放与压暗曲线。 */
    private fun logPortraitFrame(
        edge: TransitionEdge?,
        t: Float,
        scale: Float,
        dim: Float,
        state: SceneState,
        src: String,
    ) {
        val msg = "state=$state edge=$edge t=${"%.3f".format(t)} " +
            "scale=${"%.3f".format(scale)} dim=${"%.3f".format(dim)} src=$src"
        if (edge == null) {
            logThrottled("world-portrait-ch", msg)
            return
        }
        val key = "portrait:" + edge.name
        if (t < 1f) {
            if (fastDoneEdge == edge) fastDoneEdge = null
            val now = SystemClock.uptimeMillis()
            val last = fastAt[key]
            if (last != null && now - last < FAST_THROTTLE_MS) return
            fastAt[key] = now
            Lg.i(TAG, "world-portrait-ch: $msg")
            return
        }
        if (fastDoneEdge == edge) return
        fastDoneEdge = edge
        Lg.i(TAG, "world-portrait-ch: $msg")
    }

    /** 人像画布缩放：锁屏 1.1、桌面与息屏 1.0，锁屏↔桌面按官方 425ms 曲线。 */
    private fun portraitScale(edge: TransitionEdge?, t: Float, state: SceneState): Float {
        if (edge == TransitionEdge.LOCK_TO_HOME || edge == TransitionEdge.HOME_TO_LOCK) {
            val elapsed = if (edge == TransitionEdge.LOCK_TO_HOME) {
                (t * PortraitSource.TRANSITION_MS).toLong()
            } else {
                ((1f - t) * PortraitSource.TRANSITION_MS).toLong()
            }
            return PortraitSource.frameAt(elapsed).scale
        }
        val from = edge?.from ?: state
        val to = edge?.to ?: state
        val fromScale = if (from == SceneState.LOCK) PortraitSource.LOCK_SCALE else PortraitSource.REST_SCALE
        val toScale = if (to == SceneState.LOCK) PortraitSource.LOCK_SCALE else PortraitSource.REST_SCALE
        return fromScale + (toScale - fromScale) * t
    }

    /**
     * 画照片类世界：绿幕帧当内容窗口，方形网格从时钟位置展开铺满整屏。
     *
     * 帧序列按样式建一次（换样式才重建），解码在序列自己的后台线程；
     * 取不到帧就沿用上一帧，不阻塞绘制。
     */
    fun drawPhoto(
        canvas: Canvas,
        width: Float,
        height: Float,
        spec: AodSceneSpec,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float,
        dim: Float,
        wallpaperScale: Float,
        accent: Int,
        tiltDeg: Float,
        api: XposedInterface?,
        useSystemWallpaper: Boolean = true,
        framePair: Boolean = false,
        cropX: Float = 0.5f,
        cropY: Float = 0.5f,
        cropSize: Float = 1f,
        cropAngle: Float = 0f,
        onBackdrop: () -> Unit = NOOP,
        onFrameReady: () -> Unit,
    ): Boolean {
        val photo = spec.photo ?: return false
        if (width <= 0f || height <= 0f) return false
        frameEdge = edge
        frameT = t
        val ctx = Lg.processContext() ?: run {
            logThrottled("world-noctx", "进程 context 为空，世界层不画")
            return false
        }
        val bmp = backdropOrNull(useSystemWallpaper)
            ?: if (photo.id == 5 && edge == null && state == SceneState.AOD) PhotoSceneRenderer.emptyGalaxySource else null
        if (bmp == null) {
            logThrottled(
                "world-nosource",
                "世界层无底图，不画 " + backdropMissReason(useSystemWallpaper),
            )
            return false
        }
        val seq = ensureSequence(photo, api, onFrameReady) ?: return false
        val r = photoRenderer ?: runCatching { PhotoSceneRenderer(assetContext(ctx)) }
            .getOrNull()?.also { photoRenderer = it }
        if (r == null) {
            logThrottled("world-norenderer", "照片渲染器创建失败")
            return false
        }

        val aspect = height / width
        val anchor = spec.contentAnchor
        val drift = AodDrift.offsetY(SystemClock.uptimeMillis()) *
            AodClockEntry.weightOf(edge, t, state)
        val center = WorldCenterPolicy.photoCenter(anchor)
        val anchorX = center.first - 0.5f
        val anchorY = 0.5f - (center.second + drift)
        val paired = PhotoStyleMotion.pairedActive(photo.id, framePair, framePhotoOrNull() != null)
        if (edge == null) {
            PhotoStyleMotion.sampleStatic(photo, state, aspect, anchorX, anchorY, photoValues, paired)
        } else {
            PhotoStyleMotion.sample(photo, edge, t, aspect, anchorX, anchorY, photoValues, paired)
        }
        logPhotoFrame(edge, t, photo.id, photoValues.v)

        val index = photo.frameIndex(photoValues.v[PhotoStyle.SLOT_VIDEO])
        seq.frame(index)?.let { photoFrame = it }
        seq.prefetch(intArrayOf(index + 1, index + 2, index - 1, index - 2))
        val frame = photoFrame ?: run {
            logThrottled("world-noframe", "帧未解码 style=${photo.folder} index=$index")
            return false
        }

        val blurPx = photoValues.v[PhotoStyle.SLOT_BLUR]
        runCatching { r.setSource(bmp, width / height, blurPx) }
        drawBackdrop(canvas, width, height, bmp, wallpaperScale)
        onBackdrop()

        val values = photoValues.v
        val savedRotation = values[PhotoStyle.SLOT_ROTATION]
        values[PhotoStyle.SLOT_ROTATION] = savedRotation + tiltDeg
        val reveal = revealBackdrop(
            bmp, width, height, values[PhotoStyle.SLOT_PHOTO_ALPHA],
            PhotoRevealPolicy.targetOf(edge, state), wallpaperScale,
        )
        val pair = if (paired) framePhotoOrNull() else null
        // 照片内容窗口的元素偏移：与时钟/镜片同口径，只平移网格中心不换基位。
        val photoOffset = photoElementOffsetAt(edge, t)
        runCatching {
            r.draw(
                canvas, width, height, values, frame, accent,
                dim * (1f - photoValues.ratios[SceneState.AOD.ordinal]),
                blurPx, wallpaperScale,
                pair, cropX, cropY, cropSize, cropAngle,
                revealPhoto = reveal,
                centerDx = photoOffset.dx,
                centerDy = photoOffset.dy,
                galaxy = GalaxyLight.weight(photo.id, photoValues.ratios[SceneState.AOD.ordinal]),
            )
        }.onFailure {
            logThrottled("world-draw-fail", "照片绘制失败 ${it.javaClass.simpleName}")
        }
        values[PhotoStyle.SLOT_ROTATION] = savedRotation
        logThrottled(
            "world-photo",
            "style=${photo.folder} state=$state edge=$edge t=${"%.3f".format(t)} " +
                "frame=$index scale=${"%.3f".format(values[PhotoStyle.SLOT_SCALE])} " +
                "alpha=${"%.2f".format(values[PhotoStyle.SLOT_PHOTO_ALPHA])} " +
                "src=${if (stylePhotoOrNull() != null) "photo" else "wall"} " +
                "pair=${pair != null} crop=${"%.2f".format(cropX)},${"%.2f".format(cropY)}," +
                "${"%.2f".format(cropSize)},${"%.1f".format(cropAngle)} " +
                "cx=${"%.3f".format(center.first + photoOffset.dx)} " +
                "cy=${"%.3f".format(center.second + photoOffset.dy)} " +
                "ox=${"%.4f".format(photoOffset.dx)} oy=${"%.4f".format(photoOffset.dy)} " +
                "api=${api != null}",
        )
        return true
    }

    /**
     * 揭开目标底图：photoAlpha<1 时内容要混向目标态画面，否则 shader 会混到黑。
     *
     * 宿主内容层不在本层绘制范围内，故目标快照取壁纸底（含系统缩放）；
     * 按目标态+尺寸+壁纸身份判重，输入没变就复用，不逐帧建位图。
     */
    private fun revealBackdrop(
        bmp: Bitmap,
        width: Float,
        height: Float,
        photoAlpha: Float,
        target: SceneState,
        zoom: Float,
    ): Bitmap? {
        if (!PhotoRevealPolicy.needed(photoAlpha, target)) {
            logThrottled(
                "world-reveal-off",
                "alpha=${"%.3f".format(photoAlpha)} target=$target",
            )
            return null
        }
        val key = PhotoRevealPolicy.keyOf(
            target, width.toInt(), height.toInt(), System.identityHashCode(bmp),
        ) + ":${"%.3f".format(zoom)}"
        val cached = revealCache
        if (cached != null && revealKey == key && !cached.isRecycled) {
            logThrottled("world-reveal-hit", "target=$key")
            return cached
        }
        if (cached != null && revealKey == key && cached.isRecycled) {
            revealKey = null
            logThrottled("world-reveal-stale", "缓存已回收，重建 target=$target")
        }
        val rw = PhotoRevealPolicy.snapshotSide(width)
        val rh = PhotoRevealPolicy.snapshotSide(height)
        val shot = runCatching {
            val out = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
            val off = Canvas(out)
            off.scale(rw / width, rh / height)
            drawBackdrop(off, width, height, bmp, zoom, crossfade = false)
            out
        }.getOrNull() ?: run {
            logThrottled("world-reveal-fail", "快照建失败 ${rw}x$rh")
            return null
        }
        photoRenderer?.forgetReveal()
        revealCache?.recycle()
        revealCache = shot
        revealKey = key
        logThrottled("world-reveal-build", "target=$target size=${rw}x$rh alpha=${"%.3f".format(photoAlpha)}")
        return shot
    }

    /** 帧序列按样式 id 建一次；assets 走模块 APK（宿主 assets 无本模块素材）。 */
    private fun ensureSequence(
        photo: PhotoStyle,
        api: XposedInterface?,
        onReady: () -> Unit,
    ): PhotoFrameSequence? {
        val existing = sequence
        if (existing != null && sequenceStyleId == photo.id) return existing
        val a = api ?: run {
            logThrottled("world-noapi", "框架接口未绑定，帧序列不可建")
            return null
        }
        val assets = HookAssetSource.open(a) ?: run {
            logThrottled("world-noassets", "模块 assets 不可用，照片类不画")
            return null
        }
        runCatching { existing?.close() }
        val created = runCatching {
            PhotoFrameSequence(assets, photo, onReady = onReady)
        }.getOrNull() ?: run {
            logThrottled("world-nosequence", "帧序列创建失败 style=${photo.folder}")
            return null
        }
        created.prefetch(intArrayOf(photo.frames, 0, 1, 2, 3))
        sequence = created
        sequenceStyleId = photo.id
        photoFrame = null
        Lg.i(TAG, "world-sequence style=${photo.folder} frames=${photo.frames}")
        return created
    }

    /**
     * 画手绘世界：完整轨迹累积重放，画过的保留，停笔不占时长。
     *
     * 轨迹从设备息屏应用取（厂商原件不随包分发），解析在后台单飞；
     * 未就绪时返回 false 交回上层走遮罩路径，就绪回调触发重绘。
     */
    fun drawHandPaint(
        canvas: Canvas,
        width: Float,
        height: Float,
        spec: AodSceneSpec,
        state: SceneState,
        edge: TransitionEdge?,
        t: Float = 0f,
        dim: Float,
        aodAlpha: Float,
        wallpaperScale: Float = 1f,
        useSystemWallpaper: Boolean = true,
        onBackdrop: () -> Unit = NOOP,
        onFrameReady: () -> Unit,
    ): Boolean {
        val requested = spec.handPaintStyle
        if (requested <= 0 || width <= 0f || height <= 0f) return false
        val sketch = AodSketch.active
        if (drawingSketch !== sketch) {
            drawingSketch = sketch
            handPaintPlay.reset()
            handPaintRenderer?.close()
            handPaintRenderer = null
            handPaintSide = 0
            Lg.i(TAG, "world-sketch strokes=${sketch?.size ?: 0}")
        }
        val style = if (sketch == null && handPaintSilks != null && handPaintLoadedStyle > 0) handPaintLoadedStyle else requested
        frameEdge = edge
        frameT = t
        val ctx = Lg.processContext() ?: run {
            logThrottled("world-noctx", "进程 context 为空，世界层不画")
            return false
        }
        val silks = sketch ?: handPaintSilks ?: run {
            requestHandPaint(requested, ctx, onFrameReady)
            logThrottled("world-handpaint-pending", "手绘轨迹未就绪 style=$requested")
            if (aodAlpha < 1f) drawWallpaperBase(canvas, width, height, dim, wallpaperScale, useSystemWallpaper, onBackdrop)
            canvas.drawColor(AodSketch.shade(aodAlpha) shl 24)
            return true
        }
        val silk = silks.firstOrNull() ?: return false
        val density = runCatching { ctx.resources.displayMetrics.density }.getOrDefault(1f)
        val r = ensureHandPaintRenderer(HandPaintSource.canvasPx(density).toInt()) ?: return false
        val now = SystemClock.uptimeMillis()
        // 重放跟「在息屏面」而不是「边为空」：进息屏边内系统会把边再推一遍，
        // 按边为空判会把进度直接顶到 1（整幅一次冲出），且此后静止段再不重绘。
        val aodFace = state == SceneState.AOD || (edge != null && edge.to == SceneState.AOD)
        val still = edge == null && aodFace
        // 离场即停播：时间轴的「同款不打断」会一直成立，不停就再也起播不了，一次播完后同款永不重放
        if (!aodFace) HandPaintTimeline.stop(handPaintPlay)
        val totalFrames = silks.sumOf { it.totalFrames }
        val totalPoints = silks.sumOf { it.points.size }
        if (aodFace && HandPaintTimeline.start(handPaintPlay, style, now, silk.points.size, totalFrames)) {
            Lg.i(
                TAG,
                "world-handpaint-start style=$style silks=${silks.size} points=$totalPoints " +
                    "frames=$totalFrames dur=${handPaintPlay.durationMs}ms",
            )
        }
        val progress = if (aodFace) HandPaintTimeline.progressAt(handPaintPlay, now) else 1f
        val added = r.advance(style, silks, progress)
        val pend = r.pending()
        if (added > 0) {
            logThrottled(
                "world-handpaint",
                "style=$style added=$added drawn=${r.drawn()}/$totalPoints pend=$pend " +
                    "p=${"%.3f".format(progress)} still=$still",
            )
        }
        // 补画收口要留正向证据：只看「没有新增」分不清画完了还是再也没画
        if (pend == 0 && r.drawn() >= totalPoints &&
            (style != handPaintDoneStyle || handPaintPlay.originMs != handPaintDoneOrigin)
        ) {
            handPaintDoneStyle = style
            handPaintDoneOrigin = handPaintPlay.originMs
            Lg.i(
                TAG,
                "world-handpaint-done style=$style drawn=${r.drawn()}/$totalPoints " +
                    "p=${"%.3f".format(progress)} still=$still",
            )
        }
        val shade = AodSketch.shade(aodAlpha)
        val base = shade < 255 && drawWallpaperBase(
            canvas, width, height, dim, wallpaperScale, useSystemWallpaper, onBackdrop,
        )
        canvas.drawColor(shade shl 24)
        logThrottled(
            "world-handpaint-base",
            "style=$style base=$base zoom=${"%.3f".format(wallpaperScale)} dim=${"%.2f".format(dim)} " +
                "src=${backdropSourceTag(useSystemWallpaper)} sys=$useSystemWallpaper",
        )
        presentHandPaint(
            canvas, width, height, r, aodAlpha.coerceIn(0f, 1f), density,
            drift = AodDrift.offsetY(now) * AodClockEntry.weightOf(edge, t, state),
            offset = paintElementOffsetAt(edge, t),
        )
        if (pend > 0 || (aodFace && HandPaintTimeline.needsFrame(handPaintPlay, now))) onFrameReady()
        return true
    }

    /**
     * 贴累积画布：矩形与预览侧共用引擎口径，按官方 dp 边长折算的小方图。
     *
     * 官方画布不是整屏，故不能按目标短边铺满。
     */
    private fun presentHandPaint(
        canvas: Canvas,
        width: Float,
        height: Float,
        r: HandPaintRenderer,
        alpha: Float,
        density: Float,
        drift: Float = 0f,
        offset: ElementOffset = ElementOffset.ZERO,
    ) {
        val rect = HandPaintGeometry.presentRect(
            HandPaintSource.canvasPx(density),
            HandPaintSource.CENTER_Y + drift + offset.dy,
            width,
            height,
            0.5f + offset.dx,
        )
        logThrottled(
            "world-handpaint-rect",
            "left=${"%.0f".format(rect[0])} top=${"%.0f".format(rect[1])} " +
                "side=${"%.0f".format(rect[2])} dx=${"%.4f".format(offset.dx)} " +
                "dy=${"%.4f".format(offset.dy)} drift=${"%.4f".format(drift)}",
        )
        r.present(canvas, rect[0], rect[1], rect[2], alpha)
    }

    /** 手绘播放是否还在推进：供挂载方决定要不要续帧（播完且补画完即停）。 */
    fun handPaintPlaying(): Boolean {
        if (AodSketch.active == null && handPaintSilks == null) return false
        if ((handPaintRenderer?.pending() ?: 0) > 0) return true
        return HandPaintTimeline.needsFrame(handPaintPlay, SystemClock.uptimeMillis())
    }

    /**
     * 指针时钟淡入系数：笔画重放到官方延迟后才出时钟。
     *
     * 非息屏静止态恒 1（转场与锁屏/桌面直接显示完整时钟）。
     */
    fun handPaintClockFade(state: SceneState, edge: TransitionEdge?): Float {
        if (edge != null || state != SceneState.AOD) return 1f
        if (!handPaintPlay.running) return 1f
        val elapsed = SystemClock.uptimeMillis() - handPaintPlay.originMs
        return HandPaintSource.clockFadeAt(elapsed)
    }

    /** 轨迹按需解析：后台单飞，完成回调重绘；失败记账避免每帧重试。 */
    private fun requestHandPaint(style: Int, ctx: android.content.Context, onReady: () -> Unit) {
        if (handPaintRequested == style) return
        if (!handPaintLoading.compareAndSet(false, true)) return
        handPaintRequested = style
        val dir = runCatching { ctx.cacheDir }.getOrNull()
        runCatching {
            worker.execute {
                try {
                    val device = runCatching { DeviceHandPaint.obtainDevice() }.getOrNull()
                    val silks = device ?: DeviceHandPaint.obtain(style, dir)
                    handPaintSilks = silks?.takeIf { it.isNotEmpty() } ?: AodSketch.sample
                    handPaintLoadedStyle = if (device != null) HandPaintSource.DEVICE_STYLE else style
                } catch (t: Throwable) {
                    handPaintSilks = AodSketch.sample
                    Lg.w(TAG, "world-handpaint-load-fail style=$style ${t.javaClass.simpleName}")
                } finally {
                    handPaintLoading.set(false)
                    runCatching { onReady() }
                }
            }
        }.onFailure {
            handPaintLoading.set(false)
            // 提交被拒（后台队列满）不是结构性问题：复位请求标记让下一帧重试，
            // 否则本进程内手绘永远 pending。
            handPaintRequested = -1
            logThrottled("world-handpaint-noworker", "解析任务未入队 ${it.javaClass.simpleName}")
        }
    }

    /** 累积渲染器按画布边长建一次，尺寸变了才重建。 */
    private fun ensureHandPaintRenderer(requested: Int): HandPaintRenderer? {
        val side = requested.coerceIn(1, HandPaintRenderer.MAX_SIDE)
        val existing = handPaintRenderer
        if (existing != null && handPaintSide == side) return existing
        runCatching { existing?.close() }
        val created = runCatching { HandPaintRenderer(side) }.getOrNull() ?: run {
            logThrottled("world-handpaint-norenderer", "手绘渲染器创建失败 side=$side")
            return null
        }
        handPaintRenderer = created
        handPaintSide = side
        return created
    }

    // 来源切换时清掉样式判断和请求额度，下一次消费时再读缓存。
    internal fun noteSourcesChanged() {
        frameEdge = null
        frameT = 0f
        wallpaperSourceCache = null
        styleIdCache = null
        sceneKindCache = null
        wallRequestSource = null
        moduleStaticSource = false
        wallRequestTries = 0
        wallRequestAt = 0L
        refreshImages = true
        decodeMissLogged = false
        logThrottled("world-sources-changed", "下次绘制重读静态图片与壁纸来源")
    }

    /** 壁纸变更事件：清 id 让下次按需重解码（不主动解码，避免无消费时做功）。 */
    fun noteWallpaperChanged() {
        noteSourcesChanged()
        wallpaperGeneration++
        liveWallpaper = false
        liveLockWallpaper = false
        wallpaper = null
        homeWallpaper = null
        wallpaperId = -1
        wallpaperFlag = 0
        homeWallpaperId = -1
        AodStageHook.wallpaperChanged()
        logThrottled("world-wallpaper-changed", "壁纸变更，下次按需重解码")
    }

    /** 热重载/摘层：释放位图与渲染器，清账本。 */
    fun release() {
        noteSourcesChanged()
        wallpaperGeneration++
        liveLockWallpaper = false
        renderer = null
        sourceKey = null
        wallpaper = null
        wallpaperId = -1
        homeWallpaper = null
        homeWallpaperId = -1
        coverAspect = 0f
        liveWallpaper = false
        decodeMissLogged = false
        releaseStylePhoto()
        stylePhotoUri = ""
        stylePhotoOrigin = ""
        stylePhotoFails = 0
        stylePhotoRetryAt = 0L
        stylePhotoLoading.invalidate()
        releaseFramePhoto()
        framePhotoUri = ""
        framePhotoOrigin = ""
        framePhotoFails = 0
        framePhotoRetryAt = 0L
        framePhotoLoading.invalidate()
        releaseSceneSky()
        sceneSkyLoading.set(false)
        sceneSkyMissLogged = false
        runCatching { sequence?.close() }
        sequence = null
        sequenceStyleId = -1
        photoFrame = null
        photoRenderer?.forgetReveal()
        photoRenderer = null
        photoValues.reset()
        runCatching { revealCache?.recycle() }
        revealCache = null
        revealKey = null
        runCatching { handPaintRenderer?.close() }
        drawingSketch = null
        handPaintRenderer = null
        handPaintSide = 0
        handPaintSilks = null
        handPaintRequested = -1
        handPaintLoadedStyle = -1
        handPaintLoading.set(false)
        handPaintPlay.reset()
        DeviceHandPaint.reset()
        throttleAt.clear()
        pose.reset()
    }
}
