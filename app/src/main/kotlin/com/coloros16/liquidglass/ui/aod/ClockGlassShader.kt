package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import com.coloros16.liquidglass.engine.BackdropFit

/**
 * 一帧玻璃字所用的字面着色器与色散左右位移（px）。
 *
 * [sdf] 非空时绘制层优先走 AGSL 距离场折射，失败再退回 [shader]。
 */
class ClockGlass(
    val shader: Shader,
    val dispersionPx: Float,
    val sdf: ClockGlassSdf.Source? = null,
)

/**
 * 时钟玻璃着色器：把底图按 cover 取景采样进字面，再叠一道纵向高光。
 *
 * 采样框比画布放大约 [REFRACTION_ZOOM]，形成轻微放大折射；底图先降采样并按
 * [SATURATION] 降饱和（近似原版 9px 背景模糊与低饱和玻璃底）；高光自上而下渐隐，
 * 读作玻璃棱线。同一底图 / 画布尺寸 / 染色只建一次，姿态逐帧变化不重建。
 */
object ClockGlassShader {

    /** 折射取样倍率：略大于 1 才有「玻璃托起背景」的放大感。 */
    const val REFRACTION_ZOOM = 1.06f

    /** 缓存条目上限；底图或尺寸换了就淘汰最旧一条。 */
    private const val CACHE_MAX = 6

    /** 高光顶端亮度。 */
    private const val SHEEN_TOP = 0x9f3a1c

    /** 底图降采样倍数：放大后由双线性插值形成近似 9px 的柔化。 */
    const val BLUR_DOWNSCALE = 8

    /** 玻璃底饱和度（原版玻璃模式 uSaturation=10 ⇒ 10%）。 */
    const val SATURATION = 0.10f

    /** 基础染色不透明度：托住字形，底图过暗时不至于看不见。 */
    private const val TINT_BASE_ALPHA = 0x2E

    /** 「时钟玻璃染色」开关打开时的加强不透明度。 */
    private const val TINT_STRONG_ALPHA = 0x66

    /** 按时钟色合成染色值；[strong] 为染色开关档。 */
    fun tintOf(color: Int, strong: Boolean): Int {
        val a = if (strong) TINT_STRONG_ALPHA else TINT_BASE_ALPHA
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    /** 色散位移：跟字号走并夹在可读范围内。 */
    fun dispersionOf(fontPx: Float): Float =
        (fontPx * ClockGlyphPainter.DISPERSION_RATIO)
            .coerceIn(ClockGlyphPainter.DISPERSION_MIN_PX, ClockGlyphPainter.DISPERSION_MAX_PX)

    private class Key(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val tint: Int,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Key && bitmap === other.bitmap && width == other.width &&
                height == other.height && tint == other.tint

        override fun hashCode(): Int {
            var h = System.identityHashCode(bitmap)
            h = h * 31 + width
            h = h * 31 + height
            return h * 31 + tint
        }
    }

    private val cache = LinkedHashMap<Key, Shader>(CACHE_MAX, 0.75f, true)

    private class PrepKey(val bitmap: Bitmap, val width: Int, val height: Int) {
        override fun equals(other: Any?): Boolean =
            other is PrepKey && bitmap === other.bitmap && width == other.width && height == other.height

        override fun hashCode(): Int =
            (System.identityHashCode(bitmap) * 31 + width) * 31 + height
    }

    private const val PREP_MAX = 3

    private val prepared = LinkedHashMap<PrepKey, Bitmap>(PREP_MAX, 0.75f, true)

    private class BackKey(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val fine: Boolean,
    ) {
        override fun equals(other: Any?): Boolean =
            other is BackKey && bitmap === other.bitmap && width == other.width &&
                height == other.height && fine == other.fine

        override fun hashCode(): Int {
            var h = System.identityHashCode(bitmap) * 31 + width
            h = h * 31 + height
            return h * 31 + if (fine) 1 else 0
        }
    }

    private val backdrops = LinkedHashMap<BackKey, BitmapShader>(CACHE_MAX, 0.75f, true)

    /** SDF 折射会把底图采样点拉开上百像素，需比 Canvas 档更细的底以免露出块。 */
    private const val SDF_BACKDROP_DIV = 2

    private val preparedSdf = LinkedHashMap<PrepKey, Bitmap>(PREP_MAX, 0.75f, true)

    /** SDF 档底图：先按 1/8 降采样降饱和，再放大到 1/2，得到平滑的模糊底。 */
    private fun preparedSdfOf(bitmap: Bitmap): Bitmap {
        val w = (bitmap.width / SDF_BACKDROP_DIV).coerceAtLeast(1)
        val h = (bitmap.height / SDF_BACKDROP_DIV).coerceAtLeast(1)
        val key = PrepKey(bitmap, w, h)
        synchronized(preparedSdf) {
            preparedSdf[key]?.takeIf { !it.isRecycled }?.let { return it }
        }
        val small = preparedOf(bitmap)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        Canvas(out).drawBitmap(small, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
        synchronized(preparedSdf) {
            while (preparedSdf.size >= PREP_MAX) {
                val eldest = preparedSdf.keys.firstOrNull() ?: break
                preparedSdf.remove(eldest)
            }
            preparedSdf[key] = out
        }
        return out
    }

    /** 底图预处理：降采样 + 降饱和，结果按源位图身份与目标尺寸缓存。 */
    private fun preparedOf(bitmap: Bitmap): Bitmap {
        val w = (bitmap.width / BLUR_DOWNSCALE).coerceAtLeast(1)
        val h = (bitmap.height / BLUR_DOWNSCALE).coerceAtLeast(1)
        val key = PrepKey(bitmap, w, h)
        synchronized(prepared) {
            prepared[key]?.takeIf { !it.isRecycled }?.let { return it }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(SATURATION) })
        }
        Canvas(out).drawBitmap(bitmap, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
        synchronized(prepared) {
            while (prepared.size >= PREP_MAX) {
                val eldest = prepared.keys.firstOrNull() ?: break
                prepared.remove(eldest)
            }
            prepared[key] = out
        }
        return out
    }

    /**
     * 取玻璃着色器；[tint] 为 0 表示不染色，否则按该色的 RGB 以自带 alpha 叠在字面。
     *
     * 底图不可用或尺寸非正返回 null，调用方退普通文字。
     */
    fun obtain(bitmap: Bitmap?, width: Float, height: Float, tint: Int): Shader? {
        if (bitmap == null || bitmap.isRecycled || width <= 0f || height <= 0f) return null
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        val key = Key(bitmap, width.toInt(), height.toInt(), tint)
        synchronized(cache) { cache[key]?.let { return it } }
        val shader = build(bitmap, width, height, tint) ?: return null
        synchronized(cache) {
            while (cache.size >= CACHE_MAX) {
                val eldest = cache.keys.firstOrNull() ?: break
                cache.remove(eldest)
            }
            cache[key] = shader
        }
        return shader
    }

    /**
     * 底图按 cover 取景的取样着色器（Canvas 版与 AGSL 版共用）。
     *
     * 同一底图 / 画布尺寸只建一次；尺寸非正或底图回收返回 null。
     */
    internal fun backdropShader(
        bitmap: Bitmap?,
        width: Float,
        height: Float,
        fine: Boolean = false,
    ): BitmapShader? {
        if (bitmap == null || bitmap.isRecycled || width <= 0f || height <= 0f) return null
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        val key = BackKey(bitmap, width.toInt(), height.toInt(), fine)
        synchronized(backdrops) { backdrops[key]?.let { return it } }
        val src = if (fine) preparedSdfOf(bitmap) else preparedOf(bitmap)
        val rect = BackdropFit.coverRect(width, height, src.width, src.height, REFRACTION_ZOOM)
            ?: return null
        val scaleX = (rect[2] - rect[0]) / src.width
        val scaleY = (rect[3] - rect[1]) / src.height
        if (scaleX <= 0f || scaleY <= 0f) return null
        val matrix = Matrix().apply {
            setScale(scaleX, scaleY)
            postTranslate(rect[0], rect[1])
        }
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(matrix)
        }
        synchronized(backdrops) {
            while (backdrops.size >= CACHE_MAX) {
                val eldest = backdrops.keys.firstOrNull() ?: break
                backdrops.remove(eldest)
            }
            backdrops[key] = shader
        }
        return shader
    }

    private var glassOfLogged = false

    /** 玻璃字入口：Canvas 版着色器 + 可选的 AGSL 距离场来源。 */
    fun glassOf(bitmap: Bitmap?, width: Float, height: Float, tint: Int, fontPx: Float): ClockGlass? {
        val shader = obtain(bitmap, width, height, tint) ?: return null
        val sdf = ClockGlassSdf.sourceOrNull(bitmap, width, height, tint)
        if (!glassOfLogged) {
            glassOfLogged = true
            android.util.Log.i(
                "LgClockSdf",
                "glass-of size=${width.toInt()}x${height.toInt()} font=${fontPx.toInt()} sdf=${sdf != null}",
            )
        }
        return ClockGlass(shader, dispersionOf(fontPx), sdf)
    }

    private fun build(bitmap: Bitmap, width: Float, height: Float, tint: Int): Shader? {
        val base = backdropShader(bitmap, width, height) ?: return null
        val sheen = LinearGradient(
            0f, 0f, 0f, height,
            intArrayOf(SHEEN_TOP, 0x12FFFFFF, 0x38FFFFFF, 0x08FFFFFF),
            floatArrayOf(0f, 0.34f, 0.58f, 1f),
            Shader.TileMode.CLAMP,
        )
        val glass = ComposeShader(base, sheen, PorterDuff.Mode.SCREEN)
        if (tint == 0) return glass
        val alpha = Color.alpha(tint)
        if (alpha <= 0) return glass
        // 单色着色器用两端同色的线性渐变表示（ColorShader 要 API 29）。
        val solid = (tint and 0x00FFFFFF) or (alpha shl 24)
        val tintShader = LinearGradient(0f, 0f, 0f, 1f, solid, solid, Shader.TileMode.CLAMP)
        return ComposeShader(glass, tintShader, PorterDuff.Mode.SRC_ATOP)
    }

    /** 热重载或底图释放后清缓存，避免拿着回收位图的着色器。 */
    fun reset() {
        synchronized(cache) { cache.clear() }
        synchronized(prepared) { prepared.clear() }
        synchronized(preparedSdf) { preparedSdf.clear() }
        synchronized(backdrops) { backdrops.clear() }
        ClockGlassSdf.reset()
    }
}
