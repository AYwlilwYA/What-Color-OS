package com.coloros16.liquidglass.ui

import com.coloros16.liquidglass.engine.SeedlingCompactMotion
import com.coloros16.liquidglass.engine.SeedlingCutoutGeometry
import com.coloros16.liquidglass.plugin.WaveformPlugins
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingCardModePolicy
import com.coloros16.liquidglass.engine.SeedlingCardReveal
import com.coloros16.liquidglass.engine.SeedlingDemoCards
import com.coloros16.liquidglass.engine.SeedlingElement
import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import com.coloros16.liquidglass.engine.SeedlingRectSpring
import com.coloros16.liquidglass.engine.SeedlingSpring
import com.coloros16.liquidglass.engine.SeedlingTakeoverMotion
import com.coloros16.liquidglass.engine.SeedlingTemplate
import com.coloros16.liquidglass.engine.SeedlingTimerText
import kotlin.math.abs

/**
 * 流体云接管岛 App 内预览视图：与真机共用弹簧物理与内容模型，呈现液态玻璃胶囊与展开卡片。
 */
class SeedlingIslandPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val layoutParams = SeedlingLayoutParams()
    private val rect = SeedlingRectSpring(0f, 0f, 114f * density, 30f * density, stiffness = 380f, dampingRatio = 0.62f)
    private val morphSpring = SeedlingSpring(0f, 0f, stiffness = 900f, dampingRatio = 1f)
    private var lastFrameMs = 0L
    private var running = false

    var bounceDp: Float = 5f
        set(value) {
            field = value
            val z = SeedlingSpring.bounceDpToDamping(value)
            rect.x.dampingRatio = z
            rect.y.dampingRatio = z
            rect.w.dampingRatio = z
            rect.h.dampingRatio = z
        }

    internal var waveform = WaveformPlugins.registry.default.implementation
        set(value) {
            field = value
            invalidate()
        }

    var speedScale: Float = 1f

    var activity: SeedlingActivity? = demoMedia()
        set(value) {
            field = value
            if (value != null) expandedId = value.id
            retarget()
            invalidate()
        }

    var cardMode: SeedlingCardModePolicy.Mode = SeedlingCardModePolicy.Mode.APPLE
        set(value) {
            field = value
            retarget()
            invalidate()
        }

    var candidates: List<SeedlingActivity> = emptyList()
        set(value) {
            field = value
            if (expandedId == null || value.none { it.id == expandedId }) {
                expandedId = value.firstOrNull()?.id
            }
            retarget()
            invalidate()
        }

    private var expandedId: String? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vectorPath = Path()
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB8FFFFFF.toInt()
    }
    private val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val previewWaveColors = intArrayOf(0xFF7FD4FF.toInt(), 0xFFA4B8FF.toInt(), 0xFFD2A6FF.toInt(), 0xFFFF9EC8.toInt())
    private val compactPainter = SeedlingCompactPainter()
    private val regionRect = RectF()
    private val cardRect = RectF()
    private val shadowRect = RectF()
    private val workRect = RectF()
    private val satelliteRect = RectF()
    private val mediaBtnRects = LinkedHashMap<String, RectF>()
    private var hasSatellite = false

    private var downX = 0f
    private var downY = 0f

    private fun candidatePool(): List<SeedlingActivity> =
        candidates.ifEmpty { listOfNotNull(activity) }

    /** 返回当前主活动排在首位的有序活动列表。 */
    private fun orderedPool(): List<SeedlingActivity> {
        val pool = candidatePool()
        val primary = pool.firstOrNull { it.id == expandedId } ?: return pool
        return listOf(primary) + pool.filterNot { it.id == primary.id }
    }

    /** 返回展开态要显示的主活动。 */
    private fun shownActivity(): SeedlingActivity? {
        val pool = orderedPool()
        if (pool.isEmpty()) return null
        return SeedlingCardModePolicy.cardStack(cardMode, pool, expandedId).firstOrNull()
    }

    /** 计算 OP 模式在预览高度内可舒适展示的卡片列表。 */
    private fun visibleOpCards(): List<SeedlingActivity> {
        val pool = orderedPool()
        if (pool.size <= 1) return pool
        val avail = (height - expandedTop() - 12f * density).coerceAtLeast(60f * density)
        val maxCards = ((avail + opGap()) / (54f * density)).toInt().coerceIn(2, 4)
        return pool.take(maxCards)
    }

    private fun capsuleTop(): Float = 12f * density

    private fun capsuleH(): Float = layoutParams.capsuleHeightPx(density)

    private fun holeCenterX(): Float = width / 2f

    private fun holeCenterY(): Float = capsuleTop() + capsuleH() / 2f

    private fun expandedTop(): Float = capsuleTop() + capsuleH() + 8f * density

    private fun opGap(): Float = 8f * density

    private fun compactGroup(): SeedlingCompactMotion.Group {
        val pool = orderedPool()
        val act = pool.firstOrNull()
        val d = density
        val r = 7f * d
        val hole = SeedlingCutoutGeometry.Hole(holeCenterX() - r, holeCenterY() - r,
            holeCenterX() + r, holeCenterY() + r, width.toFloat())
        val media = act?.kind == SeedlingKind.MEDIA || act?.expanded?.template == SeedlingTemplate.MEDIA
        badgePaint.textSize = 10.5f * d
        val desired = if (media) {
            SeedlingCutoutGeometry.compactMediaWidth(hole, layoutParams.mediaGapPx(d),
                layoutParams.mediaPadPx(d), SeedlingCompactMotion.coverSize(layoutParams, d) / 2f, 20f * d)
        } else {
            val label = act?.let(::compactRightStatus).orEmpty()
            SeedlingCutoutGeometry.capsuleWidthForLayout(hole, layoutParams.holeGapPx(d),
                layoutParams.padEndPx(d), layoutParams.capsuleIconPx(d),
                badgePaint.measureText(label).coerceAtLeast(18f * d), 0f)
        }
        return SeedlingCompactMotion.group(width.toFloat(), desired, hole, layoutParams, d, media, pool.size)
    }

    /** 提取紧凑态右侧精简状态文案。 */
    private fun compactRightStatus(act: SeedlingActivity): String {
        val now = SystemClock.elapsedRealtime()
        return when (act.kind) {
            SeedlingKind.TIMER, SeedlingKind.RECORDING -> {
                SeedlingTimerText.display(act, now).digits.ifEmpty { "02:30" }
            }
            SeedlingKind.STATUS -> {
                act.compact.label.filter { it.isDigit() || it == '%' }.ifEmpty { "已连" }
            }
            SeedlingKind.CALL -> "通话"
            SeedlingKind.LIVE_UPDATE -> "12分"
            SeedlingKind.MESSAGE -> "消息"
            else -> act.compact.label.take(4)
        }
    }

    private fun retarget() {
        if (width <= 0 || height <= 0) return
        val expand = morphSpring.target > 0.5f
        val primary = orderedPool().firstOrNull()
        val op = expand && cardMode == SeedlingCardModePolicy.Mode.OP
        val group = compactGroup()
        val w = if (expand) {
            (width - 24f * density).coerceAtLeast(220f * density)
        } else {
            group.width
        }
        val top = if (expand) expandedTop() else capsuleTop()
        val avail = (height - top - 12f * density).coerceAtLeast(64f * density)
        val h = when {
            !expand -> capsuleH()
            op -> {
                val n = visibleOpCards().size.coerceAtLeast(1)
                SeedlingCardModePolicy.opCardHeight(n, 72f * density, opGap(), avail, 44f * density)
            }
            primary?.expanded?.template == SeedlingTemplate.MEDIA || primary?.kind == SeedlingKind.MEDIA -> {
                (156f * density).coerceAtMost(avail)
            }
            else -> (112f * density).coerceAtMost(avail)
        }
        val left = if (expand) (width - w) / 2f else group.left
        rect.setTarget(left, top, w, h)
        startFrames()
    }

    fun toggle() {
        morphSpring.setTarget(if (morphSpring.target < 0.5f) 1f else 0f)
        retarget()
    }

    private fun startFrames() {
        if (running) return
        running = true
        lastFrameMs = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrameMs) / 1000f).coerceIn(0f, 0.064f) * speedScale
        lastFrameMs = now
        val activeRect = rect.advance(dt)
        val activeMorph = morphSpring.advance(dt)

        val l = rect.x.value
        val t = rect.y.value
        val w = rect.w.value.coerceAtLeast(1f)
        val h = rect.h.value.coerceAtLeast(1f)
        regionRect.set(l, t, l + w, t + h)

        val morph = morphSpring.value.coerceIn(0f, 1f)
        val smoothMorph = morph * morph * (3f - 2f * morph)
        val op = morph > 0.5f && cardMode == SeedlingCardModePolicy.Mode.OP
        val cardRadius = layoutParams.cardRadiusPx(density)
        val radius = h / 2f + (cardRadius - h / 2f) * smoothMorph

        val pool = orderedPool()
        val primary = if (morph > 0.5f) shownActivity() else pool.firstOrNull()
        val secondary = pool.getOrNull(1)
        val accent = accentColorOf(primary)

        // APPLE 展开态多活动时绘制后方堆叠透视层
        if (morph > 0.55f && !op && pool.size > 1) {
            val stackAlpha = ((morph - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val layers = layoutParams.stackLayerCount(pool.size).coerceAtMost(2)
            for (layer in layers downTo 1) {
                val sw = layoutParams.stackWidthPx(w, layer)
                val sl = l + (w - sw) / 2f
                val peek = layoutParams.stackPeekPx(density) * layer * 0.72f
                val st = t + peek
                cardRect.set(sl, st, sl + sw, st + h)
                val layerFade = (layoutParams.stackAlpha(layer) * 0.55f * stackAlpha).coerceIn(0.12f, 0.75f)
                drawGlassSurface(canvas, cardRect, cardRadius, accentColorOf(pool.getOrNull(layer)), layerFade, expanded = true)
            }
        }

        // 绘制主胶囊或主卡片液态玻璃底
        if (morph < 0.5f) {
            drawGlassSurface(canvas, regionRect, radius, accent, 1f, expanded = false)
        } else {
            drawGlassSurface(canvas, regionRect, radius, accent, 1f, expanded = true)
        }

        // 紧凑态绘制右侧小圆副岛与两侧弧形括号
        hasSatellite = false
        if (morph < 0.3f && secondary != null) {
            val u = morph / .3f
            val satAlpha = 1f - u * u * (3f - 2f * u)
            val satD = layoutParams.satelliteSizePx(density)
            val satL = l + w + layoutParams.satelliteGapPx(density)
            val cy = t + h / 2f
            satelliteRect.set(satL, cy - satD / 2f, satL + satD, cy + satD / 2f)
            hasSatellite = true
            drawGlassSurface(canvas, satelliteRect, satD / 2f, accentColorOf(secondary), satAlpha, expanded = false)
            drawActivityIcon(canvas, secondary, satelliteRect.centerX(), cy, satD * .28f, satAlpha)
            if (pool.size >= 3) compactPainter.brackets(
                canvas, l, satelliteRect.right, cy, minOf(h, capsuleH()), density, satAlpha,
            )
        }

        // OP 模式绘制其余竖排液态玻璃卡片
        val opVisible = if (op) visibleOpCards() else emptyList()
        val opExtras = if (opVisible.size > 1) opVisible.drop(1) else emptyList()
        if (op) {
            opExtras.forEachIndexed { idx, candidate ->
                val ct = SeedlingCardModePolicy.stackTop(t, idx + 1, h, opGap())
                cardRect.set(l, ct, l + w, ct + h)
                drawGlassSurface(canvas, cardRect, cardRadius, accentColorOf(candidate), 0.96f, expanded = true)
            }
        }

        // 绘制胶囊或展开卡片内容，透明度与真机同一交叠曲线
        mediaBtnRects.clear()
        val contentA = SeedlingTakeoverMotion.contentAlpha(morph)
        if (contentA.capsule > 0f) {
            if (primary != null) {
                drawCompactContent(canvas, primary, regionRect, now, contentA.capsule)
            }
        }
        val cardAct = shownActivity() ?: primary
        if (contentA.card > 0f) {
            if (op) {
                if (cardAct != null) drawOpCardContent(canvas, cardAct, regionRect, contentA.card, isPrimary = true)
                opExtras.forEachIndexed { idx, candidate ->
                    val reveal = SeedlingCardReveal.progress(morph, idx + 1)
                    val cardA = contentA.card * reveal
                    if (cardA > 0.01f) {
                        val ct = SeedlingCardModePolicy.stackTop(t, idx + 1, h, opGap())
                        cardRect.set(l, ct, l + w, ct + h)
                        drawOpCardContent(canvas, candidate, cardRect, cardA, isPrimary = false)
                    }
                }
            } else if (cardAct != null) {
                if (cardAct.expanded.template == SeedlingTemplate.MEDIA || cardAct.kind == SeedlingKind.MEDIA) {
                    drawExpandedMediaCard(canvas, cardAct, regionRect, contentA.card)
                } else {
                    drawExpandedGenericCard(canvas, cardAct, regionRect, contentA.card)
                }
            }
        }

        // 顶部居中前置挖孔指示点始终清晰可见
        drawCameraHole(canvas)

        val needWaveformFrame = morph < 0.5f && primary != null &&
            (primary.expanded.template == SeedlingTemplate.MEDIA || primary.compact.trailing is SeedlingElement.Waveform) &&
            primary.expanded.playing
        if (activeRect || activeMorph || needWaveformFrame || compactPainter.animating(now)) {
            postInvalidateOnAnimation()
        } else {
            running = false
            if (morph > .5f && !op && cardAct?.kind == SeedlingKind.MEDIA && cardAct.expanded.playing) {
                postInvalidateDelayed(250L)
            }
        }
    }

    /** 绘制液态玻璃渐变压层、顶部镜面高光与细腻折射白边。 */
    private fun drawGlassSurface(
        canvas: Canvas,
        bounds: RectF,
        radius: Float,
        accent: Int,
        alphaFactor: Float,
        expanded: Boolean,
    ) {
        val a = alphaFactor.coerceIn(0f, 1f)
        if (a <= 0.01f) return
        val d = density

        // 柔和环境投影
        shadowPaint.shader = null
        shadowPaint.style = Paint.Style.FILL
        shadowPaint.color = withAlpha(0x36000000, a)
        shadowRect.set(bounds.left + 1f * d, bounds.top + 3f * d, bounds.right - 1f * d, bounds.bottom + 5f * d)
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        // 通透半透明液态玻璃底色渐变
        val topTint = if (expanded) blendColor(0xCC2E3648.toInt(), accent, 0.16f) else blendColor(0xE6151923.toInt(), accent, 0.08f)
        val midTint = if (expanded) blendColor(0xC21D2331.toInt(), accent, 0.09f) else 0xEB0E1118.toInt()
        val botTint = if (expanded) 0xCC131722.toInt() else 0xF0090B10.toInt()
        fillPaint.shader = LinearGradient(
            bounds.left, bounds.top, bounds.right, bounds.bottom,
            intArrayOf(withAlpha(topTint, a), withAlpha(midTint, a), withAlpha(botTint, a)),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(bounds, radius, radius, fillPaint)

        // 上半区玻璃镜面漫反射高光
        if (expanded) {
            fillPaint.shader = LinearGradient(
                bounds.left, bounds.top, bounds.left, bounds.top + bounds.height() * 0.48f,
                intArrayOf(withAlpha(0x36FFFFFF, a), withAlpha(0x0DFFFFFF, a), 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(bounds, radius, radius, fillPaint)
        } else {
            fillPaint.shader = LinearGradient(
                bounds.left, bounds.top, bounds.left, bounds.bottom,
                intArrayOf(withAlpha(0x22FFFFFF, a), 0x00FFFFFF),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(bounds, radius, radius, fillPaint)
        }
        fillPaint.shader = null

        // 细腻液态玻璃折射描边
        strokePaint.strokeWidth = (if (expanded) 1.15f else 0.95f) * d
        strokePaint.shader = LinearGradient(
            bounds.left, bounds.top, bounds.right, bounds.bottom,
            intArrayOf(
                withAlpha(if (expanded) 0x8AFFFFFF.toInt() else 0x54FFFFFF, a),
                withAlpha(if (expanded) 0x2EFFFFFF else 0x1AFFFFFF, a),
                withAlpha(if (expanded) 0x52FFFFFF else 0x30FFFFFF, a),
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(bounds, radius, radius, strokePaint)
        strokePaint.shader = null
    }

    /** 绘制顶部居中真实感前置挖孔摄像头。 */
    private fun drawCameraHole(canvas: Canvas) {
        val d = density
        val cx = holeCenterX()
        val cy = holeCenterY()
        val outerR = 7.2f * d
        iconPaint.shader = null
        iconPaint.style = Paint.Style.FILL
        iconPaint.color = 0xFF05070B.toInt()
        canvas.drawCircle(cx, cy, outerR, iconPaint)

        // 镜头内圈玻璃环
        iconPaint.color = 0xFF141D2E.toInt()
        canvas.drawCircle(cx, cy, 4.4f * d, iconPaint)
        iconPaint.color = 0xFF0A101B.toInt()
        canvas.drawCircle(cx, cy, 2.7f * d, iconPaint)

        // 左上微弱蓝白反光点
        iconPaint.color = 0x66A8DCFF
        canvas.drawCircle(cx - 1.5f * d, cy - 1.5f * d, 1.35f * d, iconPaint)

        // 细微外缘高光圈
        strokePaint.shader = null
        strokePaint.strokeWidth = 0.7f * d
        strokePaint.color = 0x26FFFFFF
        canvas.drawCircle(cx, cy, outerR, strokePaint)
    }

    /** 绘制紧凑胶囊态内容：左侧贴边专辑封面/图标 + 右侧贴边动态波形或短状态。 */
    private fun drawCompactContent(canvas: Canvas, act: SeedlingActivity, bounds: RectF, nowMs: Long, alpha: Float) {
        val d = density
        val cy = bounds.centerY()
        val isMedia = act.expanded.template == SeedlingTemplate.MEDIA || act.kind == SeedlingKind.MEDIA

        val leftPad = if (isMedia) layoutParams.mediaPadPx(d) else layoutParams.padEndPx(d)
        val iconSize = if (isMedia) SeedlingCompactMotion.coverSize(layoutParams, d) else layoutParams.capsuleIconPx(d)
        // 左侧贴边圆角封面或渐变图标
        val iconRect = RectF(bounds.left + leftPad, cy - iconSize / 2f, bounds.left + leftPad + iconSize, cy + iconSize / 2f)
        if (isMedia) {
            compactPainter.cover(canvas, act, null, iconRect, compact = true, alpha = alpha)
            compactPainter.progress(canvas, act.expanded, bounds.left, cy, bounds.width(), bounds.height(),
                d, 0xFFACB9FF.toInt(), alpha)
        } else {
            drawActivityBadgeSquare(canvas, act, iconRect, 6f * d, alpha)
        }

        // 右侧贴边动态波形或精简状态
        if (isMedia || act.compact.trailing is SeedlingElement.Waveform) {
            val playing = act.expanded.playing
            drawCompactWaveform(canvas, bounds.right - layoutParams.mediaPadPx(d) - 1.9f * d, cy, nowMs, playing, alpha)
        } else {
            val status = compactRightStatus(act)
            if (status.isNotEmpty()) {
                badgePaint.textSize = 10.5f * d
                badgePaint.color = withAlpha(accentTextColorOf(act), alpha)
                badgePaint.textAlign = Paint.Align.RIGHT
                val baseline = cy - (badgePaint.ascent() + badgePaint.descent()) / 2f
                val end = bounds.right - layoutParams.padEndPx(d)
                val available = (end - holeCenterX() - 7f * d - layoutParams.holeGapPx(d)).coerceAtLeast(0f)
                canvas.drawText(TextUtils.ellipsize(status, badgePaint, available, TextUtils.TruncateAt.END).toString(),
                    end, baseline, badgePaint)
                badgePaint.textAlign = Paint.Align.LEFT
            }
        }
    }

    /** 绘制由波形插件驱动的 4 根动态频谱波形条。 */
    private fun drawCompactWaveform(
        canvas: Canvas,
        rightEdge: Float,
        cy: Float,
        nowMs: Long,
        playing: Boolean,
        alpha: Float,
    ) {
        val d = density
        val barW = 2.4f * d
        val barGap = 2.2f * d
        val maxBarH = 12.5f * d
        val totalW = 4 * barW + 3 * barGap
        val startX = rightEdge - totalW
        val timeSec = nowMs / 1000.0
        val colors = previewWaveColors

        iconPaint.shader = null
        iconPaint.style = Paint.Style.FILL
        for (i in 0 until 4) {
            val amp = if (playing) waveform.amplitude(i, timeSec) else 0.28f
            val dot = amp < 0.5f
            val barH = if (dot) barW else (maxBarH * amp.coerceIn(0.25f, 1.05f)).coerceAtLeast(barW * 1.4f)
            val bx = startX + i * (barW + barGap)
            workRect.set(bx, cy - barH / 2f, bx + barW, cy + barH / 2f)
            iconPaint.color = withAlpha(colors[i], alpha)
            canvas.drawRoundRect(workRect, barW / 2f, barW / 2f, iconPaint)
        }
    }

    private fun drawExpandedMediaCard(canvas: Canvas, act: SeedlingActivity, bounds: RectF, alpha: Float) {
        val d = density
        val exp = act.expanded
        val pad = 16f * d

        // 左上圆角专辑封面
        val coverSize = 46f * d
        val coverRect = RectF(bounds.left + pad, bounds.top + pad, bounds.left + pad + coverSize, bounds.top + pad + coverSize)
        compactPainter.cover(canvas, act, null, coverRect, compact = false, alpha = alpha)

        // 右上来源小角标
        val srcSize = 20f * d
        val srcRect = RectF(bounds.right - pad - srcSize, bounds.top + pad + 2f * d, bounds.right - pad, bounds.top + pad + 2f * d + srcSize)
        fillPaint.shader = null
        fillPaint.color = withAlpha(0x2EFFFFFF, alpha)
        canvas.drawRoundRect(srcRect, srcSize / 2f, srcSize / 2f, fillPaint)
        strokePaint.shader = null
        strokePaint.strokeWidth = 0.8f * d
        strokePaint.color = withAlpha(0x45FFFFFF, alpha)
        canvas.drawRoundRect(srcRect, srcSize / 2f, srcSize / 2f, strokePaint)
        drawMusicNoteGlyph(canvas, srcRect.centerX(), srcRect.centerY(), 4.5f * d, withAlpha(0xE8FFFFFF.toInt(), alpha))

        // 标题与副标题
        val textLeft = coverRect.right + 12f * d
        val textAvail = (srcRect.left - textLeft - 8f * d).coerceAtLeast(40f * d)
        titlePaint.textSize = 15.5f * d
        titlePaint.color = withAlpha(Color.WHITE, alpha)
        val titleText = TextUtils.ellipsize(exp.title.ifEmpty { act.compact.label }, titlePaint, textAvail, TextUtils.TruncateAt.END)
        canvas.drawText(titleText, 0, titleText.length, textLeft, coverRect.top + 19f * d, titlePaint)

        subPaint.textSize = 12f * d
        subPaint.color = withAlpha(0xB8FFFFFF.toInt(), alpha)
        val subText = TextUtils.ellipsize(exp.subtitle.ifEmpty { "正在播放" }, subPaint, textAvail, TextUtils.TruncateAt.END)
        canvas.drawText(subText, 0, subText.length, textLeft, coverRect.top + 38f * d, subPaint)

        // 进度条与左右时间戳
        val durationMs = exp.durationMs.coerceAtLeast(1L)
        val posMs = SeedlingCompactMotion.position(exp, SystemClock.elapsedRealtime()).coerceAtMost(durationMs)
        val frac = (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

        val progressY = coverRect.bottom + 20f * d
        val leftLabel = SeedlingTimerText.format(posMs)
        val rightLabel = SeedlingTimerText.format(durationMs)
        subPaint.textSize = 10.5f * d
        subPaint.color = withAlpha(0xA6FFFFFF.toInt(), alpha)
        val timeW = subPaint.measureText("00:00")
        val timeBase = progressY - (subPaint.ascent() + subPaint.descent()) / 2f
        canvas.drawText(leftLabel, bounds.left + pad, timeBase, subPaint)
        subPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(rightLabel, bounds.right - pad, timeBase, subPaint)
        subPaint.textAlign = Paint.Align.LEFT

        val barL = bounds.left + pad + timeW + 9f * d
        val barR = bounds.right - pad - timeW - 9f * d
        val barH = 3.5f * d
        if (barR > barL) {
            fillPaint.shader = null
            fillPaint.color = withAlpha(0x36FFFFFF, alpha)
            workRect.set(barL, progressY - barH / 2f, barR, progressY + barH / 2f)
            canvas.drawRoundRect(workRect, barH / 2f, barH / 2f, fillPaint)

            val fillR = barL + (barR - barL) * frac
            fillPaint.color = withAlpha(0xF0FFFFFF.toInt(), alpha)
            workRect.set(barL, progressY - barH / 2f, fillR.coerceAtLeast(barL + barH), progressY + barH / 2f)
            canvas.drawRoundRect(workRect, barH / 2f, barH / 2f, fillPaint)
        }

        // 媒体控制区与系统卡片共用点击反馈。
        val ctrlY = (bounds.bottom - 26f * d).coerceAtLeast(progressY + 24f * d)
        val cx = bounds.centerX()
        val sideOffset = 58f * d
        val white = withAlpha(0xF5FFFFFF.toInt(), alpha)

        compactPainter.button(canvas, act.id, "prev", cx - sideOffset, ctrlY, 18f * d, alpha)
        compactPainter.button(canvas, act.id, "next", cx + sideOffset, ctrlY, 18f * d, alpha)
        val prevHitR = 20f * d
        mediaBtnRects["prev"] = RectF(cx - sideOffset - prevHitR, ctrlY - prevHitR, cx - sideOffset + prevHitR, ctrlY + prevHitR)
        drawSkipGlyph(canvas, cx - sideOffset, ctrlY, 7.5f * d, next = false, color = white)

        // 中间播放/暂停键（轻毛玻璃圆底 + 纯白矢量）
        val playR = 19f * d
        mediaBtnRects["play_pause"] = RectF(cx - playR, ctrlY - playR, cx + playR, ctrlY + playR)
        compactPainter.button(canvas, act.id, "play_pause", cx, ctrlY, playR, alpha)
        drawPlayPauseGlyph(canvas, cx, ctrlY, 7.2f * d, playing = exp.playing, color = white)

        // 下一曲
        mediaBtnRects["next"] = RectF(cx + sideOffset - prevHitR, ctrlY - prevHitR, cx + sideOffset + prevHitR, ctrlY + prevHitR)
        drawSkipGlyph(canvas, cx + sideOffset, ctrlY, 7.5f * d, next = true, color = white)
    }

    /** 绘制 APPLE 展开态非媒体通用大卡（来电、计时、进度、消息、状态等）。 */
    private fun drawExpandedGenericCard(canvas: Canvas, act: SeedlingActivity, bounds: RectF, alpha: Float) {
        val d = density
        val exp = act.expanded
        val pad = 16f * d
        val iconSize = 42f * d
        val iconRect = RectF(bounds.left + pad, bounds.top + pad, bounds.left + pad + iconSize, bounds.top + pad + iconSize)
        drawActivityBadgeSquare(canvas, act, iconRect, 12f * d, alpha)

        val textLeft = iconRect.right + 12f * d
        val textAvail = (bounds.right - pad - textLeft).coerceAtLeast(40f * d)
        titlePaint.textSize = 15.5f * d
        titlePaint.color = withAlpha(Color.WHITE, alpha)
        val title = TextUtils.ellipsize(exp.title.ifEmpty { act.compact.label }, titlePaint, textAvail, TextUtils.TruncateAt.END)
        canvas.drawText(title, 0, title.length, textLeft, iconRect.top + 18f * d, titlePaint)

        val now = SystemClock.elapsedRealtime()
        val subRaw = when {
            act.kind == SeedlingKind.TIMER || act.kind == SeedlingKind.RECORDING ->
                SeedlingTimerText.display(act, now).digits.ifEmpty { exp.subtitle }
            else -> exp.subtitle.ifEmpty { act.compact.label }
        }
        subPaint.textSize = 12f * d
        subPaint.color = withAlpha(0xB8FFFFFF.toInt(), alpha)
        val sub = TextUtils.ellipsize(subRaw, subPaint, textAvail, TextUtils.TruncateAt.END)
        canvas.drawText(sub, 0, sub.length, textLeft, iconRect.top + 36f * d, subPaint)

        // 进度条（外卖/导航等）
        val progFrac = exp.progress?.fraction ?: exp.progressFraction
        if (progFrac != null) {
            val barY = bounds.bottom - 20f * d
            val barL = bounds.left + pad
            val barR = bounds.right - pad
            val barH = 4f * d
            fillPaint.shader = null
            fillPaint.color = withAlpha(0x33FFFFFF, alpha)
            workRect.set(barL, barY - barH / 2f, barR, barY + barH / 2f)
            canvas.drawRoundRect(workRect, barH / 2f, barH / 2f, fillPaint)
            fillPaint.color = withAlpha(accentColorOf(act), alpha)
            workRect.set(barL, barY - barH / 2f, barL + (barR - barL) * progFrac.coerceIn(0.05f, 1f), barY + barH / 2f)
            canvas.drawRoundRect(workRect, barH / 2f, barH / 2f, fillPaint)
            return
        }

        // 底部液态玻璃胶囊操作键
        if (exp.actions.isNotEmpty()) {
            val count = exp.actions.size.coerceAtMost(3)
            val btnH = 28f * d
            val btnGap = 10f * d
            val totalAvail = bounds.width() - pad * 2f
            val btnW = ((totalAvail - btnGap * (count - 1)) / count).coerceAtMost(112f * d)
            val startX = bounds.right - pad - (btnW * count + btnGap * (count - 1))
            val btnTop = bounds.bottom - pad - btnH
            exp.actions.take(count).forEachIndexed { idx, action ->
                val bl = startX + idx * (btnW + btnGap)
                workRect.set(bl, btnTop, bl + btnW, btnTop + btnH)
                val pillColor = when {
                    action.symbol == "PHONE_END" -> 0xCCE53935.toInt()
                    action.symbol == "PHONE" && action.primary -> 0xCC2EC973.toInt()
                    action.primary -> 0x38FFFFFF
                    else -> 0x22FFFFFF
                }
                fillPaint.shader = null
                fillPaint.color = withAlpha(pillColor, alpha)
                canvas.drawRoundRect(workRect, btnH / 2f, btnH / 2f, fillPaint)
                strokePaint.shader = null
                strokePaint.strokeWidth = 0.8f * d
                strokePaint.color = withAlpha(0x45FFFFFF, alpha)
                canvas.drawRoundRect(workRect, btnH / 2f, btnH / 2f, strokePaint)

                badgePaint.textSize = 11.5f * d
                badgePaint.color = withAlpha(Color.WHITE, alpha)
                badgePaint.textAlign = Paint.Align.CENTER
                val base = workRect.centerY() - (badgePaint.ascent() + badgePaint.descent()) / 2f
                canvas.drawText(action.label, workRect.centerX(), base, badgePaint)
                badgePaint.textAlign = Paint.Align.LEFT
            }
        }
    }

    /** 绘制 OP 竖排多卡的每一张液态玻璃卡内容。 */
    private fun drawOpCardContent(
        canvas: Canvas,
        act: SeedlingActivity,
        bounds: RectF,
        alpha: Float,
        isPrimary: Boolean,
    ) {
        val d = density
        val pad = 12f * d
        val iconSize = (bounds.height() - 18f * d).coerceIn(26f * d, 38f * d)
        val iconRect = RectF(
            bounds.left + pad,
            bounds.centerY() - iconSize / 2f,
            bounds.left + pad + iconSize,
            bounds.centerY() + iconSize / 2f,
        )
        if (act.expanded.template == SeedlingTemplate.MEDIA || act.kind == SeedlingKind.MEDIA) {
            compactPainter.cover(canvas, act, null, iconRect, compact = false, alpha = alpha)
        } else {
            drawActivityBadgeSquare(canvas, act, iconRect, 9f * d, alpha)
        }

        val textLeft = iconRect.right + 10f * d
        val rightEdge = bounds.right - pad - 18f * d
        val avail = (rightEdge - textLeft).coerceAtLeast(32f * d)
        val title = act.expanded.title.ifEmpty { act.compact.label }
        val subtitle = act.expanded.subtitle

        titlePaint.textSize = if (isPrimary) 13.5f * d else 12.5f * d
        titlePaint.color = withAlpha(Color.WHITE, alpha)
        if (subtitle.isNotEmpty() && bounds.height() >= 48f * d) {
            val tClip = TextUtils.ellipsize(title, titlePaint, avail, TextUtils.TruncateAt.END)
            canvas.drawText(tClip, 0, tClip.length, textLeft, bounds.centerY() - 2f * d, titlePaint)
            subPaint.textSize = 11f * d
            subPaint.color = withAlpha(0xA8FFFFFF.toInt(), alpha)
            val sClip = TextUtils.ellipsize(subtitle, subPaint, avail, TextUtils.TruncateAt.END)
            canvas.drawText(sClip, 0, sClip.length, textLeft, bounds.centerY() + 13f * d, subPaint)
        } else {
            val combined = if (subtitle.isEmpty()) title else "$title · $subtitle"
            val cClip = TextUtils.ellipsize(combined, titlePaint, avail, TextUtils.TruncateAt.END)
            val base = bounds.centerY() - (titlePaint.ascent() + titlePaint.descent()) / 2f
            canvas.drawText(cClip, 0, cClip.length, textLeft, base, titlePaint)
        }

        // 右侧轻量指示箭头
        subPaint.textSize = 16f * d
        subPaint.color = withAlpha(0x88FFFFFF.toInt(), alpha)
        subPaint.textAlign = Paint.Align.RIGHT
        val chevBase = bounds.centerY() - (subPaint.ascent() + subPaint.descent()) / 2f
        canvas.drawText("›", bounds.right - pad, chevBase, subPaint)
        subPaint.textAlign = Paint.Align.LEFT
    }

    /** 绘制非媒体活动的渐变圆角图标底块与居中符号。 */
    private fun drawActivityBadgeSquare(canvas: Canvas, act: SeedlingActivity, bounds: RectF, radius: Float, alpha: Float) {
        val c0 = accentColorOf(act)
        val c1 = blendColor(c0, 0xFF101420.toInt(), 0.42f)
        fillPaint.shader = LinearGradient(
            bounds.left, bounds.top, bounds.right, bounds.bottom,
            intArrayOf(withAlpha(c0, alpha), withAlpha(c1, alpha)),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(bounds, radius, radius, fillPaint)
        fillPaint.shader = null
        drawActivityIcon(canvas, act, bounds.centerX(), bounds.centerY(), bounds.width() * 0.28f, alpha)
    }

    /** 绘制活动对应的简洁矢量图标。 */
    private fun drawActivityIcon(canvas: Canvas, act: SeedlingActivity, cx: Float, cy: Float, r: Float, alpha: Float) {
        val color = withAlpha(Color.WHITE, alpha)
        when (act.kind) {
            SeedlingKind.MEDIA -> drawMusicNoteGlyph(canvas, cx, cy, r, color)
            SeedlingKind.TIMER -> {
                strokePaint.shader = null
                strokePaint.strokeWidth = (r * 0.24f).coerceAtLeast(1.3f * density)
                strokePaint.color = color
                canvas.drawCircle(cx, cy + r * 0.06f, r * 0.82f, strokePaint)
                canvas.drawLine(cx, cy + r * 0.06f, cx, cy - r * 0.36f, strokePaint)
                canvas.drawLine(cx, cy + r * 0.06f, cx + r * 0.38f, cy + r * 0.22f, strokePaint)
            }
            SeedlingKind.CALL -> {
                iconPaint.shader = null
                iconPaint.style = Paint.Style.FILL
                iconPaint.color = color
                workRect.set(cx - r * 0.72f, cy - r * 0.32f, cx + r * 0.72f, cy + r * 0.32f)
                canvas.drawRoundRect(workRect, r * 0.3f, r * 0.3f, iconPaint)
            }
            SeedlingKind.MESSAGE -> {
                iconPaint.shader = null
                iconPaint.style = Paint.Style.FILL
                iconPaint.color = color
                workRect.set(cx - r * 0.82f, cy - r * 0.56f, cx + r * 0.82f, cy + r * 0.44f)
                canvas.drawRoundRect(workRect, r * 0.32f, r * 0.32f, iconPaint)
                vectorPath.reset()
                vectorPath.moveTo(cx - r * 0.25f, cy + r * 0.38f)
                vectorPath.lineTo(cx - r * 0.52f, cy + r * 0.78f)
                vectorPath.lineTo(cx + r * 0.12f, cy + r * 0.38f)
                vectorPath.close()
                canvas.drawPath(vectorPath, iconPaint)
            }
            SeedlingKind.LIVE_UPDATE -> {
                iconPaint.shader = null
                iconPaint.style = Paint.Style.FILL
                iconPaint.color = color
                vectorPath.reset()
                vectorPath.moveTo(cx + r * 0.75f, cy - r * 0.75f)
                vectorPath.lineTo(cx - r * 0.75f, cy - r * 0.08f)
                vectorPath.lineTo(cx - r * 0.08f, cy + r * 0.08f)
                vectorPath.lineTo(cx + r * 0.08f, cy + r * 0.75f)
                vectorPath.close()
                canvas.drawPath(vectorPath, iconPaint)
            }
            SeedlingKind.RECORDING -> {
                iconPaint.shader = null
                iconPaint.style = Paint.Style.FILL
                iconPaint.color = color
                canvas.drawCircle(cx, cy, r * 0.58f, iconPaint)
            }
            else -> {
                iconPaint.shader = null
                iconPaint.style = Paint.Style.FILL
                iconPaint.color = color
                canvas.drawCircle(cx, cy, r * 0.52f, iconPaint)
            }
        }
    }

    /** 绘制纯白双音符矢量图标。 */
    private fun drawMusicNoteGlyph(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        iconPaint.shader = null
        iconPaint.style = Paint.Style.FILL
        iconPaint.color = color
        strokePaint.shader = null
        strokePaint.strokeWidth = (r * 0.28f).coerceAtLeast(1.3f * density)
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.color = color

        val headR = r * 0.34f
        val x1 = cx - r * 0.42f
        val x2 = cx + r * 0.36f
        val y1 = cy + r * 0.46f
        val y2 = cy + r * 0.32f
        canvas.drawCircle(x1, y1, headR, iconPaint)
        canvas.drawCircle(x2, y2, headR, iconPaint)
        canvas.drawLine(x1 + headR * 0.75f, y1, x1 + headR * 0.75f, cy - r * 0.55f, strokePaint)
        canvas.drawLine(x2 + headR * 0.75f, y2, x2 + headR * 0.75f, cy - r * 0.72f, strokePaint)
        canvas.drawLine(x1 + headR * 0.75f, cy - r * 0.55f, x2 + headR * 0.75f, cy - r * 0.72f, strokePaint)
    }

    /** 绘制纯白矢量上一曲/下一曲图标。 */
    private fun drawSkipGlyph(canvas: Canvas, cx: Float, cy: Float, r: Float, next: Boolean, color: Int) {
        iconPaint.shader = null
        iconPaint.style = Paint.Style.FILL
        iconPaint.color = color
        val barW = 2.2f * density
        val dir = if (next) 1f else -1f

        // 竖杠
        val barX = cx + dir * r * 0.72f
        workRect.set(barX - barW / 2f, cy - r * 0.85f, barX + barW / 2f, cy + r * 0.85f)
        canvas.drawRoundRect(workRect, barW / 2f, barW / 2f, iconPaint)

        // 三角箭头
        vectorPath.reset()
        vectorPath.moveTo(cx + dir * r * 0.55f, cy)
        vectorPath.lineTo(cx - dir * r * 0.78f, cy - r * 0.85f)
        vectorPath.lineTo(cx - dir * r * 0.78f, cy + r * 0.85f)
        vectorPath.close()
        canvas.drawPath(vectorPath, iconPaint)
    }

    /** 绘制纯白矢量播放或暂停图标。 */
    private fun drawPlayPauseGlyph(canvas: Canvas, cx: Float, cy: Float, r: Float, playing: Boolean, color: Int) {
        iconPaint.shader = null
        iconPaint.style = Paint.Style.FILL
        iconPaint.color = color
        if (playing) {
            val barW = 3.2f * density
            val gap = 4.4f * density
            workRect.set(cx - gap / 2f - barW, cy - r * 0.88f, cx - gap / 2f, cy + r * 0.88f)
            canvas.drawRoundRect(workRect, barW / 2f, barW / 2f, iconPaint)
            workRect.set(cx + gap / 2f, cy - r * 0.88f, cx + gap / 2f + barW, cy + r * 0.88f)
            canvas.drawRoundRect(workRect, barW / 2f, barW / 2f, iconPaint)
        } else {
            vectorPath.reset()
            vectorPath.moveTo(cx + r * 0.92f, cy)
            vectorPath.lineTo(cx - r * 0.62f, cy - r * 0.9f)
            vectorPath.lineTo(cx - r * 0.62f, cy + r * 0.9f)
            vectorPath.close()
            canvas.drawPath(vectorPath, iconPaint)
        }
    }

    /** 根据活动类型返回强调色。 */
    private fun accentColorOf(act: SeedlingActivity?): Int = when (act?.kind) {
        SeedlingKind.MEDIA -> 0xFF7A8CFF.toInt()
        SeedlingKind.CALL -> 0xFF2EC973.toInt()
        SeedlingKind.TIMER -> 0xFFFF9F2E.toInt()
        SeedlingKind.RECORDING -> 0xFFFF5252.toInt()
        SeedlingKind.LIVE_UPDATE -> 0xFF3DA6FF.toInt()
        SeedlingKind.MESSAGE -> 0xFF4CD964.toInt()
        SeedlingKind.STATUS -> 0xFF34C759.toInt()
        else -> 0xFF7E8FA8.toInt()
    }

    private fun accentTextColorOf(act: SeedlingActivity): Int = when (act.kind) {
        SeedlingKind.TIMER -> 0xFFFFB85C.toInt()
        SeedlingKind.RECORDING -> 0xFFFF7A7A.toInt()
        SeedlingKind.CALL, SeedlingKind.STATUS -> 0xFF69E69B.toInt()
        SeedlingKind.LIVE_UPDATE -> 0xFF7CC4FF.toInt()
        else -> 0xE6FFFFFF.toInt()
    }

    /** 处理预览内媒体演示按钮点击并同步更新活动状态。 */
    private fun handleMediaButtonTap(x: Float, y: Float): Boolean {
        val current = shownActivity() ?: return false
        val hitId = mediaBtnRects.entries.firstOrNull { it.value.contains(x, y) }?.key ?: return false
        if (!SeedlingDemoCards.owns(current.id)) return false
        compactPainter.tap(current.id, hitId)
        val updated = SeedlingDemoCards.act(current, hitId, SystemClock.elapsedRealtime()) ?: return true
        if (candidates.isNotEmpty()) {
            candidates = candidates.map { if (it.id == current.id) updated else it }
        }
        if (activity?.id == current.id) {
            activity = updated
        }
        invalidate()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                val expanded = morphSpring.target > 0.5f
                val isHorizSwipe = abs(dx) > 2 * slop && abs(dx) > abs(dy)

                // 紧凑态横滑直接切换主活动
                if (!expanded && isHorizSwipe) {
                    val pool = orderedPool()
                    if (pool.size >= 2) {
                        val nextId = if (dx < 0) pool[1].id else pool.last().id
                        expandedId = nextId
                        activity = pool.firstOrNull { it.id == nextId }
                        retarget()
                        invalidate()
                        return true
                    }
                }

                // 紧凑态点按右侧小圆副岛平滑切换为主岛
                if (!expanded && hasSatellite && satelliteRect.contains(event.x, event.y)) {
                    val sat = orderedPool().getOrNull(1)
                    if (sat != null) {
                        expandedId = sat.id
                        activity = sat
                        retarget()
                        invalidate()
                        return true
                    }
                }

                // APPLE 展开态横滑环形切换大卡
                if (expanded && cardMode == SeedlingCardModePolicy.Mode.APPLE && isHorizSwipe) {
                    val pool = candidatePool()
                    val newId = SeedlingCardModePolicy.cycleExpanded(cardMode, pool, expandedId ?: shownActivity()?.id, if (dx < 0) 1 else -1)
                    if (newId != null) {
                        expandedId = newId
                        activity = pool.firstOrNull { it.id == newId }
                        retarget()
                        invalidate()
                    }
                    return true
                }

                // APPLE 媒体大卡点按控制键
                if (expanded && cardMode == SeedlingCardModePolicy.Mode.APPLE && handleMediaButtonTap(event.x, event.y)) {
                    performClick()
                    return true
                }

                // OP 展开态点按副卡提升为主卡
                if (expanded && cardMode == SeedlingCardModePolicy.Mode.OP) {
                    val t = rect.y.value
                    val h = rect.h.value
                    val hit = visibleOpCards().drop(1).withIndex().firstOrNull { (idx, _) ->
                        val ct = SeedlingCardModePolicy.stackTop(t, idx + 1, h, opGap())
                        event.y >= ct && event.y <= ct + h && event.x >= rect.x.value && event.x <= rect.x.value + rect.w.value
                    }?.value
                    if (hit != null) {
                        expandedId = hit.id
                        activity = hit
                        retarget()
                        invalidate()
                        return true
                    }
                }

                performClick()
                toggle()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val group = compactGroup()
        rect.snap(group.left, capsuleTop(), group.width, capsuleH())
        retarget()
        invalidate()
    }

    private fun withAlpha(color: Int, factor: Float): Int {
        val baseA = (color ushr 24) and 0xFF
        val outA = (baseA * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return (outA shl 24) or (color and 0x00FFFFFF)
    }

    private fun blendColor(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val ia = 1f - f
        fun ch(shift: Int) = (((a ushr shift) and 0xFF) * ia + ((b ushr shift) and 0xFF) * f).toInt().coerceIn(0, 255)
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    companion object {
        fun demoCandidates(): List<SeedlingActivity> = SeedlingDemoCards.samples.mapNotNull {
            SeedlingDemoCards.create(it, SystemClock.elapsedRealtime())
        }

        fun demoMedia(): SeedlingActivity = requireNotNull(SeedlingDemoCards.create("media", SystemClock.elapsedRealtime()))
    }
}
