package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import com.coloros16.liquidglass.engine.EffectOverlayPolicy
import com.coloros16.liquidglass.engine.KeyedSlotCache
import com.coloros16.liquidglass.engine.OverlaySlot
import com.coloros16.liquidglass.engine.SingleFlightPending
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.effect.EffectAreaPolicy
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.engine.effect.EffectTextureCatalog
import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import com.coloros16.liquidglass.engine.effect.EffectTextureSpec
import com.coloros16.liquidglass.engine.effect.SubjectMask
import com.coloros16.liquidglass.hook.HookAssetSource
import com.coloros16.liquidglass.hook.RuntimeWorkPolicy
import com.coloros16.liquidglass.log.Lg
import com.coloros16.liquidglass.ui.aod.AiunitMattingSource
import com.coloros16.liquidglass.ui.aod.AodBitmap
import com.coloros16.liquidglass.ui.aod.EffectTextureRenderer
import com.coloros16.liquidglass.ui.aod.FlashCardEffectRenderer
import com.coloros16.liquidglass.ui.aod.LiquidEffectRenderer
import com.coloros16.liquidglass.ui.aod.RasterEffectRenderer
import com.coloros16.liquidglass.ui.aod.MeizuGlassRenderer
import com.coloros16.liquidglass.ui.aod.SpecialAssetLoader
import com.coloros16.liquidglass.ui.aod.SubjectMaskProvider
import com.coloros16.liquidglass.ui.aod.TiltShiftRenderer
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 壁纸效果层构建：与预览同一条四类分派（魅族玻璃 / 贴图折射 / 景深 / 模糊）。
 *
 * 底图像素由 [AodWorldLayer.backdropOrNull] 提供（与世界层同一张：照片/壁纸/场景底图）；
 * 取不到时贴图档退回「只叠玻璃染色与高光」，其余三类降级为不画并记日志。
 * 事件驱动按需构建，单飞 + 效果/强度/尺寸/底图身份键去重，无轮询。
 */
object AodEffectOverlay {

    private const val TAG = "LgAodEffect"
    private const val THROTTLE_MS = 2000L
    private const val BLUR_RADIUS_PX = 18f
    private const val MASK_RETRY_MS = 60_000L

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val worker = RuntimeWorkPolicy.executor("lg-aod-effect")
    private val loading = AtomicBoolean(false)

    /**
     * 最近构建的几档效果层。
     *
     * 舞台层与息屏层按各自的绘制缩放请求同一效果：只留一张时后完成的一张会覆盖
     * 另一张，先画的一方只能退到密度不符的旧层（屏上铺贴差一档）。保留最近三档
     * 让两种缩放各取各的，超出按最久未用淘汰（不主动回收，交 GC）。
     */
    private val slots = KeyedSlotCache<Bitmap>(maxEntries = 3)

    @Volatile private var api: XposedInterface? = null

    /** 液态掩码失败退避：同一张底图一分钟内不再重跑抠图。 */
    @Volatile private var liquidMaskFailKey: String? = null

    @Volatile private var liquidMaskFailAt = 0L

    /** 在途构建期间收到的新请求；构建收尾时补做一次，避免换档被静默丢弃。 */
    private class Pending(
        val key: String,
        val effectId: String?,
        val specialId: String?,
        val intensity: Float,
        val wallBlur: Float,
        val wall: Bitmap?,
        val w: Int,
        val h: Int,
        val rasterB: Bitmap?,
        val specialIntensity: Float,
        val specialArea: String,
        val aod: Boolean,
        val patternZoom: Float,
        val refractionGear: Int,
        val onReady: () -> Unit,
    )

    private val pending = SingleFlightPending<Pending>()

    private fun logThrottled(key: String, msg: String) {
        val now = SystemClock.uptimeMillis()
        val last = throttleAt[key]
        if (last != null && now - last < THROTTLE_MS) return
        throttleAt[key] = now
        if (throttleAt.size > 64) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    fun bind(api: XposedInterface) {
        this.api = api
    }

    /**
     * 当前可用叠加层；键不匹配返回 null（构建中先用旧层，不阻塞绘制）。
     *
     * 读写顺序相反：写方先键后图，读方先图后键，保证取到的图不早于该键。
     */
    fun peek(
        effectId: String?,
        specialId: String?,
        intensity: Float,
        wall: Bitmap?,
        widthPx: Int,
        heightPx: Int,
        rasterSourceB: Bitmap? = null,
        specialIntensity: Float = intensity,
        wallBlur: Float = 0f,
        specialArea: String = EffectSettings.AREA_AUTO,
        aod: Boolean = false,
        patternZoom: Float = 1f,
        refractionGear: Int = LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
    ): Bitmap? {
        val want = keyOf(
            effectId, specialId, intensity, specialIntensity, wall, widthPx, heightPx,
            rasterSourceB, wallBlur, specialArea, aod, patternZoom, refractionGear,
        )
        val current = slots.get(want)
        if (!OverlaySlot.usable(want, want, current != null, current?.isRecycled == true)) return null
        return current
    }

    /**
     * 同一效果、同一尺寸的旧层，不校验强度/缩放等时效参数。
     *
     * 转场中纹理密度会随绘制缩放换档重建，新层就绪前的空窗用它兜住，避免整层闪没。
     * 密度与 [patternZoom] 不符时记一条诊断：这条路径只该在重建空窗里短暂命中。
     */
    fun peekSameEffect(
        effectId: String?,
        specialId: String?,
        widthPx: Int,
        heightPx: Int,
        patternZoom: Float = 1f,
    ): Bitmap? {
        val prefix = "${EffectOverlayPolicy.keyOf(effectId, widthPx, heightPx)}|$specialId|"
        val hit = slots.latestWithPrefix(prefix) { !it.isRecycled } ?: return null
        if (!hit.first.contains("|pz=${(patternZoom * 1000f).toInt()}|")) {
            logThrottled(
                "effect-density-fallback",
                "同效果旧层密度不符 id=$effectId want=$patternZoom key=${hit.first}",
            )
        }
        return hit.second
    }

    /**
     * 请求构建：键相同直接返回，构建中不重复排队。
     *
     * 返回 true 表示已排队（调用方可在新层就绪后重绘）。
     */
    fun request(
        effectId: String?,
        specialId: String?,
        intensity: Float,
        wall: Bitmap?,
        widthPx: Int,
        heightPx: Int,
        rasterSourceB: Bitmap? = null,
        specialIntensity: Float = intensity,
        wallBlur: Float = 0f,
        specialArea: String = EffectSettings.AREA_AUTO,
        aod: Boolean = false,
        patternZoom: Float = 1f,
        refractionGear: Int = LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
        onReady: () -> Unit,
    ): Boolean {
        SpecialAssetStore.read(api)
        val kind = MeizuGlassRenderer.kindOf(effectId)
        val spec = EffectTextureCatalog.find(effectId)
        val blurred = effectId == EffectCatalog.LOCK_WP_BLUR
        val liquid = specialId == EffectCatalog.LOCK_SP_LIQUID
        val raster = specialId == EffectCatalog.LOCK_SP_LENTICULAR
        val flashStyle = flashStyleOf(specialId)
        if (kind == null && spec == null && !blurred && !liquid && !raster && flashStyle == 0) {
            val wpActive = effectId != null && effectId != EffectCatalog.LOCK_WP_NONE
            // 景深主体层走 AodSubjectOverlay，其余特殊效果仍要留无画法诊断
            val spActive = specialId != null && specialId != EffectCatalog.LOCK_SP_NONE &&
                specialId != EffectCatalog.LOCK_SP_BOKEH &&
                specialId != EffectCatalog.LOCK_SP_DEPTH_3D
            if (wpActive || spActive) {
                logThrottled("effect-nokind", "该效果无可用画法 id=$effectId sp=$specialId")
            }
            clear()
            return false
        }
        if (widthPx <= 0 || heightPx <= 0) {
            logThrottled("effect-nosize", "尺寸未就绪 ${widthPx}x$heightPx")
            return false
        }
        if (kind != null || blurred || liquid || raster || flashStyle != 0) {
            if (wall == null) {
                logThrottled("effect-nowall", "无底图，该类效果需要底图 id=$effectId sp=$specialId")
                clear()
                return false
            }
        }
        val key = keyOf(
            effectId, specialId, intensity, specialIntensity, wall, widthPx, heightPx,
            rasterSourceB, wallBlur, specialArea, aod, patternZoom, refractionGear,
        )
        val slot = slots.get(key)
        if (OverlaySlot.skipRebuild(key, key, slot != null, slot?.isRecycled == true)) return false
        if (!loading.compareAndSet(false, true)) {
            pending.offer(
                Pending(
                    key, effectId, specialId, intensity, wallBlur, wall, widthPx, heightPx,
                    rasterSourceB, specialIntensity, specialArea, aod, patternZoom,
                    refractionGear, onReady,
                ),
            )
            logThrottled("effect-busy", "已有构建在途，登记待办 id=$effectId")
            return false
        }
        val a = api
        if (a == null) {
            loading.set(false)
            logThrottled("effect-noapi", "框架接口未绑定")
            return false
        }
        val assets = HookAssetSource.open(a)
        if (assets == null) {
            loading.set(false)
            logThrottled("effect-noassets", "模块 assets 不可用 id=$effectId")
            return false
        }
        val size = targetSize(widthPx, heightPx)
        Lg.i(
            TAG,
            "effect-build id=$effectId sp=$specialId k=$kind tex=${spec != null} " +
                "wall=${wall != null} i=$intensity spI=$specialIntensity blur=$wallBlur pz=$patternZoom " +
                "src=${widthPx}x$heightPx out=${size[0]}x${size[1]}",
        )
        val accepted = RuntimeWorkPolicy.guarded({ error ->
            loading.set(false)
            Lg.w(TAG, "effect-submit-fail ${error.javaClass.simpleName}: ${error.message}")
        }) {
            worker.execute {
                val built = try {
                    render(
                        assets, effectId, kind, spec, blurred, liquid, raster, flashStyle, intensity,
                        wall, size[0], size[1], specialIntensity = specialIntensity, rasterSourceB = rasterSourceB,
                        wallBlur = wallBlur, specialArea = specialArea, aod = aod,
                        patternZoom = patternZoom, refractionGear = refractionGear,
                    )
                } catch (t: Throwable) {
                    Lg.w(TAG, "effect-render-fail ${t.javaClass.simpleName}: ${t.message}")
                    null
                }
                loading.set(false)
                if (built != null) {
                    publish(key, built)
                    Lg.i(TAG, "effect-ready id=$effectId out=${built.width}x${built.height}")
                    onReady()
                }
                drainPending()
            }
        }
        if (!accepted) {
            loading.set(false)
            drainPending()
        }
        return accepted
    }

    /**
     * 同步构建一张指定尺寸的效果层（壁纸表面用）。
     *
     * 与 [request] 同一套分派，但不上舞台槽位、不做单飞：调用方在自己的 worker 上跑，
     * 尺寸由调用方给（壁纸表面按原始分辨率，不走舞台降采样）。
     */
    fun renderForSurface(
        effectId: String?,
        specialId: String?,
        intensity: Float,
        wall: Bitmap,
        widthPx: Int,
        heightPx: Int,
        rasterProgress: Float = 0f,
        rasterProgressA: Float = rasterProgress,
        rasterDirection: Float = 0f,
        rasterLowQuality: Boolean = false,
        rasterSourceB: Bitmap? = null,
        specialIntensity: Float = intensity,
        liquidTime: Float = 0f,
        liquidDisplacement: LiquidEffectMath.Field? = null,
        flashSensorX: Float = 0f,
        flashSensorY: Float = 0f,
        wallBlur: Float = 0f,
        specialArea: String = EffectSettings.AREA_AUTO,
        patternZoom: Float = 1f,
        refractionGear: Int = LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
    ): Bitmap? {
        if (widthPx <= 0 || heightPx <= 0) return null
        val kind = MeizuGlassRenderer.kindOf(effectId)
        val spec = EffectTextureCatalog.find(effectId)
        val blurred = effectId == EffectCatalog.LOCK_WP_BLUR
        val liquid = specialId == EffectCatalog.LOCK_SP_LIQUID
        val raster = specialId == EffectCatalog.LOCK_SP_LENTICULAR
        val flashStyle = flashStyleOf(specialId)
        if (kind == null && spec == null && !blurred && !liquid && !raster && flashStyle == 0) return null
        val a = api ?: return null
        val assets = HookAssetSource.open(a) ?: return null
        return render(
            assets, effectId, kind, spec, blurred, liquid, raster, flashStyle, intensity, wall,
            widthPx, heightPx, rasterProgress, rasterProgressA, rasterDirection, rasterLowQuality,
            rasterSourceB, specialIntensity, liquidTime, liquidDisplacement, flashSensorX, flashSensorY,
            wallBlur, specialArea, patternZoom = patternZoom, refractionGear = refractionGear,
        )
    }

    /**
     * 补做在途期间登记的最后一次请求。
     *
     * 只留最后一次：中间档已被更新的取代，补做也是白画。
     * 键与当前槽相同则不重排，避免自我循环。
     */
    private fun drainPending() {
        val next = pending.take() ?: return
        val slot = slots.get(next.key)
        if (!SingleFlightPending.shouldDrain(next.key, next.key, slot != null, slot?.isRecycled == true)) {
            logThrottled("effect-pending-skip", "待办与当前层一致，跳过 id=${next.effectId}")
            return
        }
        Lg.i(TAG, "effect-pending id=${next.effectId} src=${next.w}x${next.h}")
        request(
            next.effectId, next.specialId, next.intensity, next.wall, next.w, next.h,
            next.rasterB, specialIntensity = next.specialIntensity, wallBlur = next.wallBlur,
            specialArea = next.specialArea, aod = next.aod, patternZoom = next.patternZoom,
            refractionGear = next.refractionGear, onReady = next.onReady,
        )
    }

    /**
     * 壁纸效果先出底，特殊效果再压上去，双槽选中时两层都画。
     *
     * 景深主体层走 [AodSubjectOverlay]，不在此列（它要压在时钟之上）。
     * 贴图档有壁纸底时先按需糊底再折射、再叠玻璃染色；无底图只叠染色那一半。
     * 中间位图用完即回收，入参壁纸由持有方管理不在此回收。
     */
    private fun render(
        assets: android.content.res.AssetManager,
        effectId: String?,
        kind: Int?,
        spec: EffectTextureSpec?,
        blurred: Boolean,
        liquid: Boolean,
        raster: Boolean,
        flashStyle: Int,
        intensity: Float,
        wall: Bitmap?,
        widthPx: Int,
        heightPx: Int,
        rasterProgress: Float = 0f,
        rasterProgressA: Float = rasterProgress,
        rasterDirection: Float = 0f,
        rasterLowQuality: Boolean = false,
        rasterSourceB: Bitmap? = null,
        specialIntensity: Float = intensity,
        liquidTime: Float = 0f,
        liquidDisplacement: LiquidEffectMath.Field? = null,
        flashSensorX: Float = 0f,
        flashSensorY: Float = 0f,
        wallBlur: Float = 0f,
        specialArea: String = EffectSettings.AREA_AUTO,
        aod: Boolean = false,
        patternZoom: Float = 1f,
        refractionGear: Int = LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
    ): Bitmap? {
        val specialActive = liquid || raster || flashStyle != 0
        val wallBase: Bitmap? = when {
            kind != null -> renderMeizu(kind, intensity, wall, widthPx, heightPx, aod)
            spec != null -> renderTexture(assets, spec, wall, widthPx, heightPx, wallBlur, patternZoom)
            blurred && wall != null -> {
                val base = Bitmap.createScaledBitmap(wall, widthPx, heightPx, true)
                val out = TiltShiftRenderer.blurred(base, BLUR_RADIUS_PX)
                if (out !== base && base !== wall) base.recycle()
                out
            }
            specialActive -> wall
            else -> null
        }
        if (!specialActive) return wallBase
        val source = wallBase ?: return null
        val family = when {
            liquid -> EffectAreaPolicy.Family.LIQUID
            raster -> EffectAreaPolicy.Family.RASTER
            flashStyle != 0 -> EffectAreaPolicy.Family.FLASH
            else -> EffectAreaPolicy.Family.OTHER
        }
        val customMask = if (EffectAreaPolicy.kindOf(specialArea, family) == EffectAreaPolicy.Kind.CUSTOM) {
            SpecialAssetStore.mask(api, widthPx, heightPx)
        } else {
            null
        }
        val maskKind = EffectAreaPolicy.effectiveKind(specialArea, family, customMask != null)
        val areaMask = when (maskKind) {
            EffectAreaPolicy.Kind.FULL -> null
            EffectAreaPolicy.Kind.SUBJECT -> subjectMask(source, widthPx, heightPx)
            EffectAreaPolicy.Kind.BACKGROUND -> subjectMask(source, widthPx, heightPx)?.inverted()
            EffectAreaPolicy.Kind.CUSTOM -> customMask
        }
        logThrottled(
            "effect-area",
            "area=${specialArea.ifEmpty { "auto" }} family=$family kind=$maskKind mask=" +
                (areaMask?.let { "${it.width}x${it.height} cov=${"%.3f".format(it.coverage())}" } ?: "none"),
        )
        val out = when {
            liquid -> renderLiquid(
                source, specialIntensity, widthPx, heightPx, liquidTime, liquidDisplacement, areaMask,
                refractionGear,
            )
            raster -> renderRaster(
                source, specialIntensity, widthPx, heightPx,
                rasterProgress, rasterProgressA, rasterDirection, rasterLowQuality, rasterSourceB,
            )
            else -> {
                val pattern = if (flashStyle == 5) SpecialAssetStore.pattern(api) else null
                renderFlash(
                    source, flashStyle, specialIntensity, widthPx, heightPx, flashSensorX, flashSensorY, pattern,
                )
            }
        }
        val masked = if (areaMask != null && out != null && !liquid) {
            blendMasked(source, out, areaMask)
        } else {
            out
        }
        if (masked != null && masked !== out && out !== null && out !== source) out.recycle()
        if (wallBase !== wall) wallBase.recycle()
        return masked
    }

    /** 魅族三档：雾花用程序化位移场与遮罩，其余两档只用壁纸本身。 */
    private fun renderMeizu(
        kind: Int,
        intensity: Float,
        wall: Bitmap?,
        widthPx: Int,
        heightPx: Int,
        aod: Boolean = false,
    ): Bitmap? {
        if (wall == null) return null
        val scaled = Bitmap.createScaledBitmap(wall, widthPx, heightPx, true)
        // 息屏档：玻璃帧自带壁纸，底图必须先按 AOD 压暗，否则帧会以原图亮度盖掉世界层的调暗底。
        val base = if (aod) dimCopy(scaled, SystemSceneMotion.DIM_AOD) else scaled
        val fog = if (kind == MeizuGlassRenderer.FOG) MeizuGlassRenderer.fogTextures() else null
        if (kind == MeizuGlassRenderer.FOG && fog == null) {
            logThrottled("effect-fog-nogray", "雾花位移场生成失败，回退整图折射")
        }
        val out = MeizuGlassRenderer.render(
            base, kind, widthPx, heightPx, intensity, fog?.first, fog?.second, aod = aod,
        )
        if (base !== scaled && base !== wall) base.recycle()
        if (scaled !== wall) scaled.recycle()
        if (out == null) logThrottled("effect-meizu-fail", "魅族玻璃渲染不可用 kind=$kind")
        return out
    }

    /** 复制一份再整体压暗：入参壁纸归持有方，不能原地改。 */
    private fun dimCopy(src: Bitmap, dim: Float): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
        val canvas = Canvas(out)
        val paint = Paint()
        paint.color = android.graphics.Color.argb((dim.coerceIn(0f, 1f) * 255f).toInt(), 2, 4, 10)
        canvas.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), paint)
        return out
    }

    /** 贴图档：需要背景模糊时先糊底，再按法线折射，最后叠玻璃染色与高光。 */
    private fun renderTexture(
        assets: android.content.res.AssetManager,
        spec: EffectTextureSpec,
        wall: Bitmap?,
        widthPx: Int,
        heightPx: Int,
        blurAmount: Float,
        patternZoom: Float = 1f,
    ): Bitmap? {
        val source = EffectTextureRenderer.decode(assets, spec.texturePath)
        if (source == null) {
            logThrottled("effect-decode", "贴图解码失败 ${spec.texturePath}")
            return null
        }
        logThrottled(
            "effect-tex-src",
            "id=${spec.effectId} src=${source.width}x${source.height} " +
                "ls=${spec.layoutScale} gsc=${spec.glassScale} pz=$patternZoom out=${widthPx}x$heightPx",
        )
        try {
            if (wall == null) {
                logThrottled("effect-tex-nowall", "贴图档无底图，只叠玻璃染色 id=${spec.effectId}")
                return EffectTextureRenderer.render(
                    source, spec, widthPx, heightPx,
                    blurred = EffectTextureCatalog.usesBlurVariant(spec, blurAmount),
                    patternZoom = patternZoom,
                )
            }
            val base = Bitmap.createScaledBitmap(wall, widthPx, heightPx, true)
            val backdrop = if (EffectTextureCatalog.needsBlurAt(spec, blurAmount)) {
                AodBitmap.blurGaussian(
                    base,
                    EffectTextureCatalog.blurStep(spec, blurAmount),
                    EffectTextureCatalog.blurRadius(spec, blurAmount),
                    widthPx.toFloat() / wall.width,
                )
            } else {
                base
            }
            val out = EffectTextureRenderer.compose(
                backdrop, source, spec, widthPx, heightPx,
                EffectTextureCatalog.usesBlurVariant(spec, blurAmount),
                patternZoom = patternZoom,
            )
            if (backdrop !== base && backdrop !== wall) backdrop.recycle()
            if (base !== wall) base.recycle()
            return out
        } finally {
            source.recycle()
        }
    }

    /** 液态档：焦散位移 + 高光，强度由滑杆折算（0 为原图）；可选触摸位移场。 */
    private fun renderLiquid(
        wall: Bitmap,
        intensity: Float,
        widthPx: Int,
        heightPx: Int,
        timeSeconds: Float,
        displacement: LiquidEffectMath.Field?,
        mask: SubjectMask?,
        refractionGear: Int,
    ): Bitmap? {
        val out = LiquidEffectRenderer.render(
            wall, widthPx, heightPx, intensity,
            timeSeconds = timeSeconds,
            mask = mask,
            displacement = displacement,
            refractionGear = refractionGear,
        )
        if (out == null) logThrottled("effect-liquid-fail", "液态渲染不可用")
        return out
    }

    /**
     * 主体掩码：与原版 area=2 同口径，取主体抠图灰度图（r=g）。
     *
     * 抠图缺失时按整屏生效（与原版无掩码路径一致），并留一条诊断；
     * 失败按底图身份退避一分钟，避免每次换档都重跑 AI 推理。
     */
    private fun subjectMask(wall: Bitmap, widthPx: Int, heightPx: Int): SubjectMask? {
        if (!SubjectMaskProvider.installed()) {
            AiunitMattingSource.ensureInstalled(Lg.processContext())
        }
        if (!SubjectMaskProvider.installed()) {
            logThrottled("effect-area-nomask", "掩码来源未接入，效果按整屏生效")
            return null
        }
        val key = "${System.identityHashCode(wall)}:${wall.width}x${wall.height}:${widthPx}x$heightPx"
        if (key == liquidMaskFailKey && SystemClock.uptimeMillis() - liquidMaskFailAt < MASK_RETRY_MS) return null
        return try {
            val mask = SubjectMaskProvider.maskFor(wall, widthPx, heightPx)
            if (mask == null) {
                liquidMaskFailKey = key
                liquidMaskFailAt = SystemClock.uptimeMillis()
                logThrottled("effect-area-mask-null", "抠图未产出掩码，效果按整屏生效")
            } else {
                liquidMaskFailKey = null
                logThrottled(
                    "effect-area-mask",
                    "掩码 ${mask.width}x${mask.height} coverage=${"%.3f".format(mask.coverage())}",
                )
            }
            mask
        } catch (t: Throwable) {
            liquidMaskFailKey = key
            liquidMaskFailAt = SystemClock.uptimeMillis()
            Lg.w(TAG, "effect-area-mask-fail ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    /** 按掩码把效果层混回原图：m=1 取效果，m=0 取原图；掩码尺寸与效果层对齐。 */
    private fun blendMasked(base: Bitmap, effect: Bitmap, mask: SubjectMask): Bitmap? {
        val w = effect.width
        val h = effect.height
        if (w <= 0 || h <= 0) return effect
        if (mask.width != w || mask.height != h) {
            val scaled = mask.resampled(w, h)
            return blendMasked(base, effect, scaled)
        }
        val effectPixels = IntArray(w * h)
        effect.getPixels(effectPixels, 0, w, 0, 0, w, h)
        val basePixels = if (base.width == w && base.height == h) {
            val p = IntArray(w * h)
            base.getPixels(p, 0, w, 0, 0, w, h)
            p
        } else {
            val scaled = Bitmap.createScaledBitmap(base, w, h, true)
            val p = IntArray(w * h)
            scaled.getPixels(p, 0, w, 0, 0, w, h)
            if (scaled !== base) scaled.recycle()
            p
        }
        val out = IntArray(w * h)
        for (i in out.indices) {
            val m = (mask.alpha[i].toInt() and 0xFF) / 255f
            val e = effectPixels[i]
            val b = basePixels[i]
            val a = blendChannel(e ushr 24, b ushr 24, m)
            val r = blendChannel((e shr 16) and 0xFF, (b shr 16) and 0xFF, m)
            val g = blendChannel((e shr 8) and 0xFF, (b shr 8) and 0xFF, m)
            val bl = blendChannel(e and 0xFF, b and 0xFF, m)
            out[i] = (a shl 24) or (r shl 16) or (g shl 8) or bl
        }
        // 渲染器产物由 createBitmap(int[]) 生成，是不可变位图，不能原地 setPixels。
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blendChannel(effect: Int, base: Int, m: Float): Int {
        val v = (effect * m + base * (1f - m))
        return v.toInt().coerceIn(0, 255)
    }

    /** 闪卡静态帧：按样式分派到对应渲染器。 */
    private fun renderFlash(
        wall: Bitmap,
        style: Int,
        intensity: Float,
        widthPx: Int,
        heightPx: Int,
        sensorX: Float = 0f,
        sensorY: Float = 0f,
        pattern: SpecialAssetLoader.Pattern? = null,
    ): Bitmap? {
        val out = when (style) {
            2 -> FlashCardEffectRenderer.renderD2(
                wall, widthPx, heightPx, intensity, sensorX = sensorX, sensorY = sensorY,
            )
            3 -> FlashCardEffectRenderer.renderD3(
                wall, widthPx, heightPx, intensity, soX = sensorX, soY = sensorY,
            )
            4 -> FlashCardEffectRenderer.renderD4(wall, widthPx, heightPx, intensity)
            5 -> FlashCardEffectRenderer.renderD5(
                wall, widthPx, heightPx, intensity, sensorX = sensorX, sensorY = sensorY,
                pattern = pattern?.pixels,
                patternWidth = pattern?.width ?: 0,
                patternHeight = pattern?.height ?: 0,
            )
            1 -> FlashCardEffectRenderer.render(
                wall, widthPx, heightPx, intensity, sensorX = sensorX, sensorY = sensorY,
            )
            else -> FlashCardEffectRenderer.render(wall, widthPx, heightPx, intensity)
        }
        if (out == null) logThrottled("effect-flash-fail", "闪卡渲染不可用 style=$style")
        return out
    }

    /** 闪卡样式编号：0 非闪卡，1 d1，2 d2，3 d3，4 d4，5 d5。 */
    private fun flashStyleOf(id: String?): Int = when (id) {
        EffectCatalog.LOCK_SP_FLASH_CARD -> 1
        EffectCatalog.LOCK_SP_FLASH_CARD_D2 -> 2
        EffectCatalog.LOCK_SP_FLASH_CARD_D3 -> 3
        EffectCatalog.LOCK_SP_FLASH_CARD_D4 -> 4
        EffectCatalog.LOCK_SP_FLASH_CARD_D5 -> 5
        else -> 0
    }

    /** 光栅帧：进度由陀螺仪角度给出，静止时停在与原版一致的 A 图。 */
    private fun renderRaster(
        wall: Bitmap,
        intensity: Float,
        widthPx: Int,
        heightPx: Int,
        progress: Float,
        progressA: Float,
        direction: Float,
        lowQuality: Boolean,
        sourceB: Bitmap?,
    ): Bitmap? {
        val out = RasterEffectRenderer.render(
            wall, widthPx, heightPx, intensity,
            progress, 1f, sourceB, progressA, direction, sourceB == null, lowQuality,
        )
        if (out == null) logThrottled("effect-raster-fail", "光栅渲染不可用")
        return out
    }

    /**
     * 换层：只摘引用不主动回收。
     *
     * 绘制线程可能已经取走旧层正在画，后台线程 recycle 会让它画到已回收位图上。
     * 旧层交由 GC 在无人引用后释放。
     */
    private fun publish(key: String, bitmap: Bitmap) {
        slots.put(key, bitmap)
    }

    fun clear() {
        slots.clear()
    }

    /** 把叠加层画进调用方给的取景框；框由 `BackdropFit` 折算，与壁纸底同框。 */
    fun draw(canvas: Canvas, bitmap: Bitmap, rect: RectF, paint: Paint) {
        canvas.drawBitmap(bitmap, null, rect, paint)
    }

    /** 键含效果/特殊效果/强度/壁纸身份：任一变了都要重建，否则滑杆与换壁纸不生效。 */
    private fun keyOf(
        effectId: String?,
        specialId: String?,
        intensity: Float,
        specialIntensity: Float,
        wall: Bitmap?,
        widthPx: Int,
        heightPx: Int,
        rasterSourceB: Bitmap? = null,
        wallBlur: Float = 0f,
        specialArea: String = EffectSettings.AREA_AUTO,
        aod: Boolean = false,
        patternZoom: Float = 1f,
        refractionGear: Int = LiquidEffectMath.DEFAULT_REFRACTION_GEAR,
    ): String {
        val base = EffectOverlayPolicy.keyOf(effectId, widthPx, heightPx)
        val wallId = if (wall == null) 0 else System.identityHashCode(wall)
        val wallSize = if (wall == null) "-" else "${wall.width}x${wall.height}"
        val rasterB = if (rasterSourceB == null) "-" else "${System.identityHashCode(rasterSourceB)}"
        return "$base|$specialId|$intensity|$specialIntensity|$wallBlur|$wallId|$wallSize|$rasterB" +
            "|ar=$specialArea|aod=$aod|pz=${(patternZoom * 1000f).toInt()}|rg=$refractionGear|sa${SpecialAssetStore.version}"
    }

    private fun targetSize(widthPx: Int, heightPx: Int): IntArray =
        EffectOverlayPolicy.targetSize(widthPx, heightPx)

    fun release() {
        clear()
        pending.clear()
        api = null
    }
}