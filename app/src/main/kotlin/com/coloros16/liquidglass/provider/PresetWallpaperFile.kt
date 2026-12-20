package com.coloros16.liquidglass.provider

import android.content.Context
import android.graphics.*
import com.coloros16.liquidglass.engine.PresetBackdrop
import com.coloros16.liquidglass.log.Lg
import java.io.File
import kotlin.math.*
import kotlin.random.Random

internal object PresetWallpaperFile {
    @Synchronized
    fun read(context: Context, id: Int): File? {
        val theme = PresetBackdrop.asset(id) ?: return null
        val out = File(context.cacheDir, "backdrop-v1-$id.jpg")
        if (out.isFile && out.length() > 0) return out
        return runCatching {
            val temp = File(context.cacheDir, "backdrop-v1-$id.tmp")
            val image = Bitmap.createBitmap(1260, 2772, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(image)
                canvas.scale(1.26f, 1.26f)
                Art(canvas, theme).paint(context, id != theme.code)
                temp.outputStream().buffered().use { check(image.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                check(temp.renameTo(out))
                Lg.i("LgAodPhoto", "preset ready id=$id")
                out
            } finally {
                image.recycle()
            }
        }.onFailure { Lg.w("LgAodPhoto", "preset failed id=$id", it) }.getOrNull()
    }

    private class Art(val c: Canvas, val theme: PresetBackdrop) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
        val random = Random(theme.code)
        val clamp = Shader.TileMode.CLAMP

        fun paint(context: Context, home: Boolean) {
            c.save()
            if (home) c.scale(1.08f, 1.08f, 500f, 900f)
            when (theme) {
                PresetBackdrop.GALAXY -> {
                    val sky = context.assets.open("aod/scene_sky.webp").use { BitmapFactory.decodeStream(it) }
                    val z = max(1000f / sky.width, 2200f / sky.height)
                    val left = (1000f - sky.width * z) / 2f
                    val top = (2200f - sky.height * z) / 2f
                    c.drawBitmap(sky, null, RectF(left, top, 1000f - left, 2200f - top), p)
                    sky.recycle()
                }
                PresetBackdrop.MOON -> {
                    wash(0x020515, 0x101f4c, 0x6987be, 0x1b204a)
                    glow(590f, 1060f, 790f, 0x663789f5)
                    stars(1050)
                    glow(704f, 912f, 300f, 0x5572afff)
                    p.shader = RadialGradient(640f, 851f, 176f, 0xfff6fbff.toInt(), 0xff98bcfa.toInt(), clamp)
                    c.drawCircle(704f, 912f, 107f, p)
                    p.shader = null
                    p.color = 0xff203e77.toInt()
                    c.drawCircle(672f, 878f, 106f, p)
                    ridges(1260f, 0x324881, 0x233162, 0x0f1a38, 0x081125)
                }
                PresetBackdrop.RIDGE -> {
                    wash(0x102c45, 0x82b9c9, 0xffdeb0, 0x203557)
                    glow(677f, 1120f, 640f, 0xdfffe7bf.toInt())
                    ridges(1000f, 0xadc4b6, 0x799ba3, 0x4e7388, 0x335476, 0x163851, 0x092336)
                }
                PresetBackdrop.DAWN -> {
                    wash(0x2c2454, 0xbd7191, 0xffc982, 0x4d263f)
                    glow(540f, 1035f, 610f, 0xddff953a.toInt())
                    p.color = 0xfffff4c8.toInt()
                    c.drawCircle(540f, 1035f, 120f, p)
                    ridges(1200f, 0xde8965, 0xb5565a, 0x662f4c, 0x321d3d)
                }
                PresetBackdrop.SAIL -> {
                    wash(0x072355, 0x129bc6, 0x00cfca, 0x023660)
                    ribbons(0x073880, 0x04d4ea, 0x69f7a2)
                }
                PresetBackdrop.AFTERGLOW -> {
                    wash(0x201527, 0xa95433, 0xffc568, 0x6c241c)
                    ribbons(0x461131, 0xe3532c, 0xffdd88)
                }
                PresetBackdrop.COAST -> {
                    wash(0x0158a0, 0x00a2e3, 0x87e4ff, 0x196585)
                    glow(50f, 954f, 930f, 0x75ffffff)
                    palm(1140f, 330f, 61f, 0.9f)
                    palm(1180f, 1010f, 103f, 1.28f)
                    palm(-280f, 2090f, -87f, 1.02f)
                }
            }
            c.restore()
            if (home) c.drawColor(0x29071021)
        }

        private fun wash(vararg colors: Int) {
            p.shader = LinearGradient(0f, 0f, 100f, 2100f, colors.map { it or Color.BLACK }.toIntArray(),
                floatArrayOf(0f, .39f, .62f, 1f), clamp)
            c.drawRect(0f, 0f, 1000f, 2200f, p)
            p.shader = null
        }

        private fun glow(x: Float, y: Float, r: Float, color: Int) {
            p.shader = RadialGradient(x, y, r, color, color and 0xffffff, clamp)
            c.drawCircle(x, y, r, p)
            p.shader = null
        }

        private fun stars(count: Int) {
            repeat(count) {
                p.color = Color.argb(random.nextInt(55, 246), 221, 238, 255)
                c.drawCircle(random.nextFloat() * 1000f, random.nextFloat() * 1280f, random.nextFloat().pow(5) * 2f + .5f, p)
            }
        }

        private fun ridges(start: Float, vararg colors: Int) {
            colors.forEachIndexed { i, color ->
                val y = start + i * 162f
                val path = Path()
                path.moveTo(-10f, 2300f)
                val phase = random.nextFloat() * 6.28f
                var noise = 0f
                for (x in -10..1010 step 2) {
                    noise = noise * .984f + (random.nextFloat() - .5f) * 8f
                    val h = y + 110 * sin(x * .006f + phase) + 45 * sin(x * .013f - phase) +
                        19 * sin(x * .029f + phase) + noise
                    path.lineTo(x.toFloat(), h)
                }
                path.lineTo(1010f, 2300f)
                path.close()
                val base = color or Color.BLACK
                p.shader = LinearGradient(0f, y - 115f, 0f, y + 300f, base,
                    if (i == colors.lastIndex) 0xff030d19.toInt() else Color.rgb(
                        (Color.red(base) * .68 + 76).toInt(), (Color.green(base) * .68 + 77).toInt(),
                        (Color.blue(base) * .68 + 80).toInt()), clamp)
                c.drawPath(path, p)
            }
            p.shader = null
        }

        private fun ribbons(deep: Int, mid: Int, rim: Int) {
            repeat(6) { i ->
                val y = 620f + i * 245f
                val shape = Path().apply {
                    moveTo(-80f, y + 265f)
                    cubicTo(330f, y + 680f, 625f + i * 60f, y - 620f, 1140f, y - 200f)
                    lineTo(1140f, 2260f)
                    lineTo(-80f, 2260f)
                    close()
                }
                p.shader = LinearGradient(260f, y - 110f, 730f, y + 264f, intArrayOf(
                    rim or Color.BLACK, mid or Color.BLACK, deep or Color.BLACK),
                    floatArrayOf(0f, .42f, 1f), clamp)
                c.drawPath(shape, p)
                p.shader = null
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2.8f
                p.color = 0x70ffffff
                c.drawPath(shape, p)
                p.style = Paint.Style.FILL
            }
        }

        private fun palm(x: Float, y: Float, angle: Float, scale: Float) {
            c.save()
            c.translate(x, y)
            c.rotate(angle)
            c.scale(scale, scale)
            for (i in 0..36) {
                val t = i / 36f
                val d = 1160f * t
                val offset = 128f * sin(t * 3.14f)
                for (side in intArrayOf(-1, 1)) {
                    val len = side * (420f - 385f * t * t) * (.88f + random.nextFloat() * .19f)
                    val blade = Path().apply {
                        moveTo(offset, d)
                        quadTo(offset + len * .64f, d + 32f, offset + len, d + 265f)
                        quadTo(offset + len * .72f, d + 90f, offset, d + 21f)
                    }
                    p.shader = LinearGradient(offset, d, offset + len, d + 265f,
                        0xff0e402f.toInt(), if (side == 1) 0xff93c834.toInt() else 0xff538f2d.toInt(), clamp)
                    c.drawPath(blade, p)
                }
            }
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = 10f
            p.color = 0xff4a782b.toInt()
            c.drawPath(Path().apply { moveTo(0f, 0f); quadTo(255f, 580f, 0f, 1160f) }, p)
            p.style = Paint.Style.FILL
            c.restore()
        }
    }
}
