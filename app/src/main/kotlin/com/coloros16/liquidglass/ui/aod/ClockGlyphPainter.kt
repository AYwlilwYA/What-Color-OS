package com.coloros16.liquidglass.ui.aod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.coloros16.liquidglass.engine.ClockPerspective
import com.coloros16.liquidglass.engine.edit.AodSceneCapsule
import com.coloros16.liquidglass.engine.edit.ClockInfo
import com.coloros16.liquidglass.engine.edit.ClockInfoText
import com.coloros16.liquidglass.engine.edit.ClockLayout
import java.time.LocalDate

/**
 * 时钟文本唯一绘制件：时间 + 日期 + 附加信息，两套编辑画布与预览共用。
 *
 * 字号走 [ClockLayout.fontPx]；命中框按实测字串宽度回写，供拖动与手柄命中。
 * 画笔一律克隆后再改，不污染调用方共享 Paint。
 */
object ClockGlyphPainter {

    /**
     * 手绘款官方文本排布：日期/信息行字号与行心偏移，时间与日期走黄绿→青绿渐变。
     *
     * 偏移以时间字号为单位；官方布局用 dp 排布，时间字号即 54dp，故两者同尺度。
     */
    data class HandPaintRows(
        val dateSizeRatio: Float,
        val dateCenterOffset: Float,
        val infoCenterOffset: Float,
        val colorStart: Int,
        val colorEnd: Int,
    )

    /** SDF 缺失诊断只报一次，避免每分钟刷屏。 */
    private var sdfMissLogged = false

    /** 日期字号相对时间字号的比例。 */
    const val DATE_SIZE_RATIO = 0.132f

    /** 日期基线相对时间字号的下移比例。 */
    const val DATE_BASELINE_RATIO = 0.64f

    /** 日期字距。 */
    const val DATE_LETTER_SPACING = 0.10f

    /** 附加信息行距（相对日期字号）。 */
    const val INFO_LINE_RATIO = 1.6f

    /** 附加信息图标与文字的间距（相对日期字号）。 */
    const val INFO_ICON_GAP_RATIO = 0.32f

    /** 附加信息图标底边相对信息行基线的上移比例（相对图标边长）。 */
    const val INFO_ICON_BASELINE_RATIO = 0.82f

    /** 命中框纵向半高相对字号的比例。 */
    const val BOUNDS_HALF_HEIGHT_RATIO = 0.45f

    /** 场景胶囊主标题相对日期字号的比例。 */
    const val CAPSULE_TITLE_RATIO = 1.02f

    /** 场景胶囊副标题相对日期字号的比例。 */
    const val CAPSULE_SUB_RATIO = 0.92f

    /** 场景胶囊内边距相对主标题字号的比例。 */
    const val CAPSULE_PAD_RATIO = 0.72f

    /** 场景胶囊与附加信息行的间距相对主标题字号的比例。 */
    const val CAPSULE_GAP_RATIO = 1.05f

    /** 场景胶囊圆角相对高度的比例。 */
    const val CAPSULE_ROUND_RATIO = 0.30f

    /** 日期不透明度。 */
    const val DATE_ALPHA = 0.62f

    /** 玻璃字色散位移相对时间字号的比例（上下限夹住，避免大字糊边）。 */
    const val DISPERSION_RATIO = 0.0035f

    /** 色散位移下限（px）。 */
    const val DISPERSION_MIN_PX = 0.8f

    /** 色散位移上限（px）。 */
    const val DISPERSION_MAX_PX = 3.2f

    /** 玻璃字色散左右两道的颜色：暖边在左、冷边在右。 */
    const val DISPERSION_WARM = 0xFFFF453A.toInt()
    const val DISPERSION_COOL = 0xFF32D0FF.toInt()

    /** 玻璃字色散单道不透明度。 */
    const val DISPERSION_ALPHA = 42

    /** 玻璃字边缘光宽度相对字号的比例（原版按 SDF 法线取 rim，无固定宽度）。 */
    const val RIM_LIGHT_RATIO = 0.012f

    /** 边缘光宽度上下限（px）。 */
    const val RIM_LIGHT_MIN_PX = 1.0f
    const val RIM_LIGHT_MAX_PX = 3.0f

    /** 边缘光双光源端亮度：左上主光取原版 RIM_LIGHT_COLOR 的 alpha 0.4。 */
    const val RIM_LIGHT_TOP = 0x66FFFFFF
    const val RIM_LIGHT_BOTTOM = 0x40FFFFFF

    /** 边缘光宽度：跟字号走并夹在可读范围内。 */
    fun rimWidthOf(fontPx: Float): Float =
        (fontPx * RIM_LIGHT_RATIO).coerceIn(RIM_LIGHT_MIN_PX, RIM_LIGHT_MAX_PX)

    /** 附加信息文案；无数据返回 null。 */
    fun infoText(
        info: ClockInfo,
        date: LocalDate = LocalDate.now(),
        weather: String? = null,
    ): String? = ClockInfoText.text(info, date, weather)

    /**
     * 量时间串在给定字号/字型/字距/横向拉伸下的宽高；左上布局反算中心点用。
     *
     * [paint] 为调用方暂存画笔，会改写其 typeface/textSize/letterSpacing/textScaleX。
     */
    fun measureTime(
        paint: Paint,
        fontPx: Float,
        time: String,
        typeface: Typeface,
        letterSpacing: Float,
        stretchX: Float = 1f,
    ): FloatArray {
        if (fontPx <= 0f || time.isEmpty()) return floatArrayOf(0f, 0f)
        val sx = if (stretchX > 0f) stretchX else 1f
        paint.typeface = typeface
        paint.textSize = fontPx
        paint.letterSpacing = letterSpacing
        paint.textScaleX = sx
        val fm = paint.fontMetrics
        return floatArrayOf(paint.measureText(time), fm.descent - fm.ascent)
    }

    /**
     * 画时钟并回写命中框。
     *
     * [fontPx] 为已合成的最终字号；[bounds] 与 [paddingPx] 决定命中框横向留白。
     * [infoOverride] 非空时替换默认附加信息文案；[infoIcon] 非空时画在文案左侧。
     * 返回实际使用的时间字号，非正输入返回 0 且不画。
     */
    fun draw(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        fontPx: Float,
        time: String,
        date: String,
        timeColor: Int,
        dateColor: Int,
        timeTypeface: Typeface,
        dateTypeface: Typeface,
        letterSpacing: Float,
        info: ClockInfo,
        timePaint: Paint,
        datePaint: Paint,
        bounds: RectF,
        paddingPx: Float,
        stretchX: Float = 1f,
        stretchY: Float = 1f,
        infoOverride: String? = null,
        infoIcon: Bitmap? = null,
        sceneCapsule: AodSceneCapsule? = null,
        tilt: ClockPerspective.Tilt? = null,
        glass: ClockGlass? = null,
        handPaint: HandPaintRows? = null,
    ): Float {
        if (fontPx <= 0f) return 0f
        val sx = if (stretchX > 0f) stretchX else 1f
        val sy = if (stretchY > 0f) stretchY else 1f
        val dateSize = if (handPaint != null) fontPx * handPaint.dateSizeRatio else fontPx * DATE_SIZE_RATIO
        val main = Paint(timePaint).apply {
            textSize = fontPx
            typeface = timeTypeface
            this.letterSpacing = letterSpacing
            color = timeColor
            alpha = 255
            textAlign = Paint.Align.CENTER
            textScaleX = sx
            isAntiAlias = true
            isSubpixelText = true
            isFilterBitmap = true
        }
        val sub = Paint(datePaint).apply {
            textSize = dateSize
            typeface = dateTypeface
            // 官方 DateView/AodTextView 无字距属性（默认 0）；手绘款按官方版式必须为 0，
            // 沿用 0.10 会把日期行撑宽约 30px。
            this.letterSpacing = if (handPaint != null) 0f else DATE_LETTER_SPACING
            color = dateColor
            alpha = (DATE_ALPHA * 255f).toInt()
            textAlign = Paint.Align.CENTER
            textScaleX = sx
            isAntiAlias = true
            isSubpixelText = true
        }
        val tiltSave = if (tilt != null && !tilt.identity) {
            val projected = Matrix()
            projected.setValues(
                ClockPerspective.matrix(main.measureText(time), fontPx * 2f, tilt),
            )
            canvas.save().also {
                canvas.translate(cx, cy)
                canvas.concat(projected)
                canvas.translate(-cx, -cy)
            }
        } else {
            -1
        }
        val save = if (sy != 1f) canvas.save().also { canvas.scale(1f, sy, cx, cy) } else -1
        val metrics = main.fontMetrics
        val timeBaseline = cy - (metrics.ascent + metrics.descent) / 2f
        val sdfShader = if (glass != null) {
            ClockGlassSdf.obtain(
                glass.sdf, time, timeTypeface, fontPx, letterSpacing, sx, cx, timeBaseline,
            )
        } else {
            null
        }
        if (glass != null && sdfShader == null && !sdfMissLogged) {
            sdfMissLogged = true
            android.util.Log.w("LgClockSdf", "sdf-miss hasSource=${glass.sdf != null}")
        }
        if (glass != null) main.shader = sdfShader ?: glass.shader
        if (glass == null && handPaint != null) {
            main.shader = handPaintGradient(
                time, cx - main.measureText(time) / 2f, timeBaseline, main, handPaint,
            )
        }
        if (glass != null && glass.dispersionPx > 0f) {
            // 色散：暖冷两道各偏一个像素级位移，压在字面下缘形成彩色棱边。
            val fringe = Paint(main).apply {
                shader = null
                alpha = DISPERSION_ALPHA
            }
            fringe.color = DISPERSION_WARM
            canvas.drawText(time, cx - glass.dispersionPx, timeBaseline, fringe)
            fringe.color = DISPERSION_COOL
            canvas.drawText(time, cx + glass.dispersionPx, timeBaseline, fringe)
        }
        canvas.drawText(time, cx, timeBaseline, main)
        if (glass != null && sdfShader == null) {
            // 边缘光：AGSL 距离场已按法线出 rim，这里只给回退档描边（原版 uGeneratorLight1/2）。
            val halfText = main.measureText(time) / 2f
            val gl = cx - halfText
            val gr = cx + halfText
            val gt = timeBaseline + metrics.ascent
            val gb = timeBaseline + metrics.descent
            val rim = Paint(main).apply {
                shader = null
                style = Paint.Style.STROKE
                strokeWidth = rimWidthOf(fontPx)
                alpha = 255
                color = 0xFFFFFFFF.toInt()
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            }
            rim.shader = LinearGradient(
                gl, gt, gr, gb, RIM_LIGHT_TOP, 0x00FFFFFF, Shader.TileMode.CLAMP,
            )
            canvas.drawText(time, cx, timeBaseline, rim)
            rim.shader = LinearGradient(
                gr, gb, gl, gt, RIM_LIGHT_BOTTOM, 0x00FFFFFF, Shader.TileMode.CLAMP,
            )
            canvas.drawText(time, cx, timeBaseline, rim)
        }
        val dateBaseline = if (handPaint == null) {
            cy + fontPx * DATE_BASELINE_RATIO
        } else {
            val fm = sub.fontMetrics
            cy + fontPx * handPaint.dateCenterOffset - (fm.ascent + fm.descent) / 2f
        }
        if (glass == null && handPaint != null) {
            sub.shader = handPaintGradient(
                date, cx - sub.measureText(date) / 2f, dateBaseline, sub, handPaint,
            )
        }
        canvas.drawText(date, cx, dateBaseline, sub)
        val infoLine = infoOverride ?: infoText(info)
        val icon = infoIcon?.takeIf { !it.isRecycled }
        var infoBaseline = Float.NaN
        if (infoLine != null || icon != null) {
            val baseline = if (handPaint == null) {
                dateBaseline + sub.textSize * INFO_LINE_RATIO
            } else {
                val fm = sub.fontMetrics
                cy + fontPx * handPaint.infoCenterOffset - (fm.ascent + fm.descent) / 2f
            }
            infoBaseline = baseline
            val iconSize = if (icon != null) sub.textSize else 0f
            val gap = if (icon != null && infoLine != null) sub.textSize * INFO_ICON_GAP_RATIO else 0f
            val textW = if (infoLine != null) sub.measureText(infoLine) else 0f
            var x = cx - (iconSize + gap + textW) / 2f
            if (icon != null) {
                val top = baseline - iconSize * INFO_ICON_BASELINE_RATIO
                val iconPaint = Paint(sub).apply {
                    isFilterBitmap = true
                    if (handPaint != null) shader = handPaintGradient(
                        infoLine ?: "", x, baseline, sub, handPaint,
                    )
                }
                canvas.drawBitmap(icon, null, RectF(x, top, x + iconSize, top + iconSize), iconPaint)
                x += iconSize + gap
            }
            if (infoLine != null) {
                val left = Paint(sub).apply { textAlign = Paint.Align.LEFT }
                if (handPaint != null) {
                    left.shader = handPaintGradient(infoLine, x, baseline, left, handPaint)
                }
                canvas.drawText(infoLine, x, baseline, left)
            }
        }
        if (sceneCapsule != null) {
            drawSceneCapsule(canvas, cx, dateBaseline, infoBaseline, sub, dateColor, sceneCapsule)
        }
        if (save >= 0) canvas.restoreToCount(save)
        if (tiltSave >= 0) canvas.restoreToCount(tiltSave)

        val halfW = main.measureText(time) / 2f + paddingPx
        val halfH = fontPx * BOUNDS_HALF_HEIGHT_RATIO * sy
        bounds.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        return fontPx
    }

    /** 手绘款字色：按该行外接框从左上到右下铺黄绿→青绿，官方 `linearGradientStart/End=lt/rb`。 */
    private fun handPaintGradient(
        text: String,
        left: Float,
        baseline: Float,
        paint: Paint,
        rows: HandPaintRows,
    ): LinearGradient {
        val fm = paint.fontMetrics
        val width = paint.measureText(text).coerceAtLeast(1f)
        return LinearGradient(
            left, baseline + fm.ascent,
            left + width, baseline + fm.descent,
            rows.colorStart, rows.colorEnd, Shader.TileMode.CLAMP,
        )
    }

    /**
     * 场景胶囊：圆角底板 + 左侧图标砖 + 主标题 / 副标题。
     *
     * 位置取附加信息行（无则日期行）下方居中，跟随时钟缩放与透明度。
     */
    private fun drawSceneCapsule(
        canvas: Canvas,
        cx: Float,
        dateBaseline: Float,
        infoBaseline: Float,
        base: Paint,
        color: Int,
        capsule: AodSceneCapsule,
    ) {
        val titleSize = base.textSize * CAPSULE_TITLE_RATIO
        val subSize = base.textSize * CAPSULE_SUB_RATIO
        val title = Paint(base).apply {
            textSize = titleSize
            textAlign = Paint.Align.LEFT
            this.color = color
            alpha = 242
        }
        val sub = Paint(base).apply {
            textSize = subSize
            letterSpacing = 0f
            textAlign = Paint.Align.LEFT
            this.color = color
            alpha = 190
        }
        val pad = titleSize * CAPSULE_PAD_RATIO
        val brick = titleSize * 1.5f
        val iconGap = titleSize * 0.55f
        val lineGap = titleSize * 0.22f
        val titleW = title.measureText(capsule.title)
        val subtitle = capsule.subtitle
        val subW = if (subtitle != null) sub.measureText(subtitle) else 0f
        val textW = maxOf(titleW, subW)
        val titleH = title.fontMetrics.let { it.descent - it.ascent }
        val subH = if (subtitle != null) sub.fontMetrics.let { it.descent - it.ascent } else 0f
        val innerH = titleH + if (subtitle != null) lineGap + subH else 0f
        val height = maxOf(innerH, brick) + pad * 2f
        val width = pad * 2f + brick + iconGap + textW
        val anchor = if (infoBaseline.isNaN()) dateBaseline + base.textSize * 1.9f else infoBaseline
        val top = anchor + titleSize * CAPSULE_GAP_RATIO
        val left = cx - width / 2f
        val rect = RectF(left, top, left + width, top + height)
        val radius = height * CAPSULE_ROUND_RATIO
        val board = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = 0x33000000
        }
        canvas.drawRoundRect(rect, radius, radius, board)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = titleSize * 0.055f
            this.color = color
            alpha = 60
        }
        canvas.drawRoundRect(rect, radius, radius, edge)
        val brickRect = RectF(
            left + pad, top + (height - brick) / 2f,
            left + pad + brick, top + (height + brick) / 2f,
        )
        val brickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
            alpha = 34
        }
        canvas.drawRoundRect(brickRect, brick * 0.30f, brick * 0.30f, brickPaint)
        val glyph = Paint(base).apply {
            textSize = brick * 0.62f
            typeface = Typeface.DEFAULT
            letterSpacing = 0f
            textAlign = Paint.Align.CENTER
            this.color = color
            alpha = 224
        }
        val glyphChar = capsule.title.firstOrNull()?.toString() ?: "·"
        val gm = glyph.fontMetrics
        val glyphBaseline = brickRect.centerY() - (gm.ascent + gm.descent) / 2f
        canvas.drawText(glyphChar, brickRect.centerX(), glyphBaseline, glyph)
        val textLeft = left + pad + brick + iconGap
        val titleTop = top + (height - innerH) / 2f
        canvas.drawText(capsule.title, textLeft, titleTop - title.fontMetrics.ascent, title)
        if (subtitle != null) {
            val subBaseline = titleTop + titleH + lineGap - sub.fontMetrics.ascent
            canvas.drawText(subtitle, textLeft, subBaseline, sub)
        }
    }
}