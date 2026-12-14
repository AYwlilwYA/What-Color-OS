package com.coloros16.liquidglass.ui

import android.graphics.*
import android.os.SystemClock
import com.coloros16.liquidglass.engine.SeedlingActivity
import com.coloros16.liquidglass.engine.SeedlingCompactMotion
import com.coloros16.liquidglass.engine.SeedlingExpanded

/** One per view. Draw in local units, keeping the same silhouettes in preview and SystemUI. */
internal class SeedlingCompactPainter {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val clip = Path()
    private val outline = Path()
    private val segment = Path()
    private val measure = PathMeasure()
    private val box = RectF()
    private val camera = Camera()
    private val matrix = Matrix()
    private val artwork = arrayOf(
        LinearGradient(-1f, -1f, 1f, 1f, intArrayOf(0xfff89a75.toInt(), 0xffa95798.toInt(), 0xff304694.toInt()), null, Shader.TileMode.CLAMP),
        LinearGradient(-1f, 1f, 1f, -1f, 0xff2e3b76.toInt(), 0xff69dfd0.toInt(), Shader.TileMode.CLAMP),
        LinearGradient(-1f, 0f, 1f, 1f, 0xff7454de.toInt(), 0xffe89ed6.toInt(), Shader.TileMode.CLAMP),
    )

    fun brackets(c: Canvas, left: Float, right: Float, cy: Float, h: Float, d: Float, alpha: Float) {
        if (alpha <= 0f) return
        val r = minOf(h * .49f, 15f * d)
        pen.style = Paint.Style.STROKE
        pen.shader = null
        // Two concentric strokes keep the arcs legible on both white and black wallpapers.
        for (side in 0..1) {
            val outer = if (side == 0) left - 5.6f * d else right + 5.6f * d
            val x = if (side == 0) outer + r else outer - r
            val start = if (side == 0) 136f else -44f
            box.set(x - r, cy - r, x + r, cy + r)
            pen.strokeWidth = 3.8f * d
            pen.color = Color.argb((205 * alpha).toInt(), 9, 12, 19)
            c.drawArc(box, start, 88f, false, pen)
            pen.strokeWidth = 1.35f * d
            pen.color = Color.argb((215 * alpha).toInt(), 233, 239, 252)
            c.drawArc(box, start, 88f, false, pen)
        }
    }

    /** Playback advances clockwise from the top midpoint. No guessed progress for live sources. */
    fun progress(c: Canvas, e: SeedlingExpanded, left: Float, cy: Float, w: Float, h: Float,
                 d: Float, tint: Int, alpha: Float) {
        if (e.durationMs <= 0 || w < h || h < 6f * d || alpha <= 0f) return
        val fraction = SeedlingCompactMotion.position(e, SystemClock.elapsedRealtime()).toFloat() / e.durationMs
        if (fraction <= 0f) return
        val r = h / 2f - 1.15f * d
        val x0 = left + h / 2f
        val x1 = left + w - h / 2f
        outline.rewind()
        outline.moveTo(left + w / 2f, cy - r)
        outline.arcTo(x1 - r, cy - r, x1 + r, cy + r, -90f, 180f, false)
        outline.arcTo(x0 - r, cy - r, x0 + r, cy + r, 90f, 180f, false)
        outline.close()
        measure.setPath(outline, true)
        segment.rewind()
        measure.getSegment(0f, measure.length * fraction, segment, true)
        pen.style = Paint.Style.STROKE
        pen.shader = null
        pen.color = tint
        pen.alpha = (215 * alpha).toInt()
        pen.strokeWidth = 1.2f * d
        c.drawPath(segment, pen)
    }

    private var pulseStart = -1000L
    private var pulseAction = ""
    private var pulseOwner = ""
    private val sparkX = FloatArray(8) { kotlin.math.cos(it * Math.PI / 4 + .21).toFloat() }
    private val sparkY = FloatArray(8) { kotlin.math.sin(it * Math.PI / 4 + .21).toFloat() }

    fun tap(owner: String, action: String) {
        pulseStart = SystemClock.uptimeMillis()
        pulseAction = action
        pulseOwner = owner
    }

    fun animating(now: Long) = flipping(now) || now - pulseStart in 0L..319L

    fun button(c: Canvas, owner: String, action: String, x: Float, y: Float, r: Float, alpha: Float) {
        val elapsed = SystemClock.uptimeMillis() - pulseStart
        val active = elapsed in 0L..319L && pulseOwner == owner && pulseAction == action
        val t = if (active) elapsed / 320f else 1f
        val fade = (1f - t) * alpha
        val main = action == "play_pause"
        val radius = if (main) r else r * .86f
        pen.style = Paint.Style.FILL
        pen.shader = null
        pen.color = Color.argb((((if (main) 50 else 24) * alpha) + 48 * fade).toInt(), 237, 241, 255)
        c.drawCircle(x, y, radius, pen)
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = r * .038f
        pen.color = Color.argb((60 * alpha + 108 * fade).toInt(), 234, 240, 255)
        c.drawCircle(x, y, radius, pen)
        if (!active) return
        val travel = radius * (1f + .52f * (1f - (1f - t) * (1f - t)))
        pen.color = Color.argb((168 * fade).toInt(), 189, 219, 255)
        c.drawCircle(x, y, travel, pen)
        pen.style = Paint.Style.FILL
        for (i in sparkX.indices) {
            val distance = travel + r * t * (if (i % 2 == 0) .32f else .12f)
            pen.color = Color.argb((240 * fade).toInt(), 224, 238, 255)
            c.drawCircle(x + distance * sparkX[i], y + distance * sparkY[i], r * .072f * (1f - t), pen)
        }
    }

    private var current: Bitmap? = null
    private var previous: Bitmap? = null
    private var key: String? = null
    private var source: String? = null
    private var oldIndex = 0
    private var index = 0
    private var flipStart: Long? = null

    private fun flipping(now: Long): Boolean = flipStart?.let { now - it < SeedlingCompactMotion.FLIP_MS } == true

    /** Returns true once when a same-session track change needs a finite frame callback. */
    fun cover(c: Canvas, act: SeedlingActivity, bitmap: Bitmap?, bounds: RectF, compact: Boolean, alpha: Float): Boolean {
        val now = SystemClock.uptimeMillis()
        val e = act.expanded
        val id = act.compact.contentId.ifEmpty { e.title }
        val changed = key != id && source == act.id
        if (key != id || source != act.id) {
            previous = if (changed) current else null
            oldIndex = index
            index = Math.floorMod(id.hashCode(), artwork.size)
            key = id
            source = act.id
            flipStart = if (changed) now else null
        }
        current = bitmap
        val angle = flipStart?.let { SeedlingCompactMotion.flipDegrees(now - it) } ?: 180f
        if (angle >= 180f) {
            previous = null
            flipStart = null
        }
        val front = angle < 90f
        val image = if (front) previous else current
        val radius = bounds.width() / 2f
        if (radius <= 0f) return false
        val save = c.save()
        try {
            c.translate(bounds.centerX(), bounds.centerY())
            if (angle < 180f) {
                camera.save()
                camera.setLocation(0f, 0f, -maxOf(8f, radius / 8f))
                camera.rotateY(if (front) angle else angle - 180f)
                camera.getMatrix(matrix)
                camera.restore()
                c.concat(matrix)
            }
            c.scale(radius, radius)
            val curve = if (compact) 1f else .38f
            box.set(-1f, -1f, 1f, 1f)
            clip.rewind()
            clip.addRoundRect(box, curve, curve, Path.Direction.CW)
            c.clipPath(clip)
            if (compact) {
                val phase = SeedlingCompactMotion.position(e, SystemClock.elapsedRealtime()) % 16000L
                c.rotate(phase * (360f / 16000f))
            }
            pen.style = Paint.Style.FILL
            pen.color = Color.WHITE
            pen.alpha = (255 * alpha).toInt()
            if (image != null && !image.isRecycled) {
                val extent = minOf(image.width, image.height).coerceAtLeast(1).toFloat()
                box.set(-image.width / extent, -image.height / extent, image.width / extent, image.height / extent)
                c.drawBitmap(image, null, box, pen)
            } else {
                pen.shader = artwork[if (front) oldIndex else index]
                c.drawRect(box, pen)
                pen.shader = null
                pen.color = Color.argb((230 * alpha).toInt(), 255, 236, 198)
                c.drawCircle(.29f, -.32f, .31f, pen)
                pen.color = Color.argb((160 * alpha).toInt(), 43, 35, 95)
                c.drawCircle(-.63f, 1.38f, 1.38f, pen)
                c.drawCircle(.85f, 1.23f, 1.13f, pen)
            }
            if (compact) {
                pen.color = Color.argb((204 * alpha).toInt(), 11, 12, 21)
                c.drawCircle(0f, 0f, .21f, pen)
                pen.color = Color.argb((225 * alpha).toInt(), 239, 240, 253)
                c.drawCircle(0f, 0f, .084f, pen)
            }
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = .055f
            pen.color = Color.argb((80 * alpha).toInt(), 255, 255, 255)
            c.drawRoundRect(-.97f, -.97f, .97f, .97f, curve, curve, pen)
        } finally {
            c.restoreToCount(save)
        }
        return changed
    }
}
