package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 原版 shader 逐行转写对照：p1 焦散、p2 合成、mb 掩码高斯。
 *
 * 参考实现照抄 `reference/extracted/openalive/engine-assets/assets/natural_effects/` 下的 p1/p2/mb，
 * 常量与循环顺序全部独立书写，不引用被测对象里的常量，避免两边一起改后仍然假绿。
 * 原版用 float，参考实现用 double，比较留小容差。
 */
class LiquidShaderParityTest {

    private class RefTap(val u: Double, val v: Double, val radius: Double, val strength: Double)

    private fun normalize(x: Double, y: Double): DoubleArray {
        val len = sqrt(x * x + y * y)
        return if (len < 1e-9) doubleArrayOf(1.0, 0.0) else doubleArrayOf(x / len, y / len)
    }

    private fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /** p1.glsl `_fc`：返回总幅度与梯度（total, gradX, gradY）。 */
    private fun refGradient(
        u: Double,
        v: Double,
        ratio: Double,
        time: Double,
        size: Double,
        waves: Double,
        lowDirX: Double = 1.0,
        lowDirY: Double = 0.3,
    ): DoubleArray {
        val waveU = u * ratio
        val waveV = v
        val lowDir = normalize(lowDirX, lowDirY)
        val lowProj = waveU * lowDir[0] + waveV * lowDir[1]
        val lowPhase = lowProj * 1.0 - time * 2.0
        val lowAmp = sin(lowPhase) * 0.08 * waves
        var spaceX = waveU * 30.0 / size + lowDir[0] * lowAmp
        var spaceY = waveV * 30.0 / size + lowDir[1] * lowAmp
        var timePhase = time * 7.0
        var total = 0.0
        var gradX = 0.0
        var gradY = 0.0
        for (i in 0 until 25) {
            val vb = i.toDouble()
            val vc = 1.0 - (2.0 * vb + 1.0) / 25.0
            val vd = sqrt(max(1.0 - vc * vc, 0.0))
            val ve = vb * 2.399963
            val dx = cos(ve) * vd
            val dy = sin(ve) * vd
            val dz = vc
            val phase = dx * spaceX + dy * spaceY + dz * timePhase
            val amplitude = exp(sin(phase) - 1.0)
            val dAmplitude = amplitude * cos(phase)
            val warpStep = dAmplitude * -0.66
            spaceX += dx * warpStep
            spaceY += dy * warpStep
            timePhase += dz * warpStep
            total += amplitude
            gradX += dx * dAmplitude
            gradY += dy * dAmplitude
        }
        return doubleArrayOf(total / 25.0, gradX / 25.0, gradY / 25.0)
    }

    /** p1.glsl main 的法线：`normalize(vec3(-gradient * 2, 1))`。 */
    private fun refNormal(
        u: Double,
        v: Double,
        ratio: Double,
        time: Double,
        size: Double,
        waves: Double,
    ): DoubleArray {
        val g = refGradient(u, v, ratio, time, size, waves)
        val nx = -g[1] * 2.0
        val ny = -g[2] * 2.0
        val nlen = sqrt(nx * nx + ny * ny + 1.0)
        return doubleArrayOf(nx / nlen, ny / nlen)
    }

    /** p1.glsl `_fc` + `_fd` + main 的 r/g/b/a 四通道。 */
    private fun refCaustic(
        u: Double,
        v: Double,
        ratio: Double,
        time: Double,
        size: Double,
        caustic: Double,
        waves: Double,
        highlights: Double,
        taps: List<RefTap>,
        tapRadiusScale: Double = 1.0,
    ): DoubleArray {
        val g = refGradient(u, v, ratio, time, size, waves)
        val total = g[0]
        val nx = -g[1] * 2.0
        val ny = -g[2] * 2.0
        val nlen = sqrt(nx * nx + ny * ny + 1.0)
        val nxn = nx / nlen
        val nyn = ny / nlen
        var tap = 0.0
        for (t in taps) {
            val dx = (u - t.u) * ratio
            val dy = v - t.v
            val d = sqrt(dx * dx + dy * dy)
            val r = t.radius * ratio * tapRadiusScale
            if (r <= 0.0) continue
            tap += smoothstep(r, r * 0.5, d) * t.strength
        }
        val cubed = total * total * total
        val causticX = nxn * caustic + nxn * tap * 0.1
        val causticY = nyn * caustic + nyn * tap * 0.1
        val highlight = cubed * highlights + cubed * tap
        val norm = abs(causticX) + abs(causticY) + 0.0001
        val tapRatio = (abs(nxn * tap * 0.1) + abs(nyn * tap * 0.1)) / norm
        val tapHighlightRatio = (cubed * tap) / (highlight + 0.0001)
        return doubleArrayOf(causticX, causticY, highlight, max(tapRatio, tapHighlightRatio))
    }

    /** p2.glsl `_fb`：四边 0.12 的 smoothstep 渐隐。 */
    private fun refEdgeFade(u: Double, v: Double): Double {
        val ex = smoothstep(0.0, 0.12, min(u, 1.0 - u))
        val ey = smoothstep(0.0, 0.12, min(v, 1.0 - v))
        return ex * ey
    }

    /** p2.glsl main：无掩码（u_hasMask=0）时的折射、采样、高光与钳位。 */
    private fun refComposite(
        source: IntArray,
        width: Int,
        height: Int,
        time: Double,
        caustic: Double,
        waves: Double,
        highlights: Double,
        taps: List<RefTap>,
        highlightRgb: Int,
        alpha: Double,
    ): IntArray {
        val ratio = width.toDouble() / height.toDouble()
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val v = (y + 0.5) / height
            for (x in 0 until width) {
                val u = (x + 0.5) / width
                val c = refCaustic(u, v, ratio, time, 1.0, caustic, waves, highlights, taps)
                val lowDir = normalize(1.0, 0.3)
                val lowProj = u * ratio * lowDir[0] + v * lowDir[1]
                val lowPhase = lowProj * 1.0 - time * 2.0
                val lowAmp = sin(lowPhase) * 0.08 * waves
                val edge = refEdgeFade(u, v)
                val su = (u + c[0] * edge + lowDir[0] * lowAmp * edge).coerceIn(0.0, 1.0)
                val sv = (v + c[1] * edge + lowDir[1] * lowAmp * edge).coerceIn(0.0, 1.0)
                val rgb = bilinear(source, width, height, su, sv)
                val hr = ((highlightRgb shr 16) and 0xFF) / 255.0
                val hg = ((highlightRgb shr 8) and 0xFF) / 255.0
                val hb = (highlightRgb and 0xFF) / 255.0
                val r = (((rgb shr 16) and 0xFF) / 255.0 + hr * c[2]).coerceIn(0.0, 1.0)
                val g = (((rgb shr 8) and 0xFF) / 255.0 + hg * c[2]).coerceIn(0.0, 1.0)
                val b = ((rgb and 0xFF) / 255.0 + hb * c[2]).coerceIn(0.0, 1.0)
                out[y * width + x] = (255 shl 24) or
                    ((r * 255.0).toInt() shl 16) or
                    ((g * 255.0).toInt() shl 8) or
                    (b * 255.0).toInt()
            }
        }
        return out
    }

    private fun bilinear(source: IntArray, w: Int, h: Int, u: Double, v: Double): Int {
        val fx = (u * w - 0.5).coerceIn(0.0, (w - 1).toDouble())
        val fy = (v * h - 0.5).coerceIn(0.0, (h - 1).toDouble())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        fun mix(a: Int, b: Int, t: Double): Double = a + (b - a) * t
        fun mixD(a: Double, b: Double, t: Double): Double = a + (b - a) * t
        fun ch(shift: Int): Int = mixD(
            mix((source[y0 * w + x0] shr shift) and 0xFF, (source[y0 * w + x1] shr shift) and 0xFF, tx),
            mix((source[y1 * w + x0] shr shift) and 0xFF, (source[y1 * w + x1] shr shift) and 0xFF, tx),
            ty,
        ).toInt().coerceIn(0, 255)
        return (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    @Test
    fun `焦散四通道与原版 p1 逐点一致`() {
        val taps = listOf(RefTap(0.31, 0.42, 0.3, 0.4), RefTap(0.72, 0.18, 0.22, 0.25))
        val implTaps = taps.map { LiquidEffectMath.Tap(it.u.toFloat(), it.v.toFloat(), it.radius.toFloat(), it.strength.toFloat()) }
        val params = LiquidEffectMath.Params(
            caustic = 0.1064f,
            highlights = 0.96f,
            waves = 0.08f,
            lowWaveDirX = 1f,
            lowWaveDirY = 0.3f,
            taps = implTaps,
        )
        val ratio = 0.4629
        var worst = 0.0
        for (time in doubleArrayOf(0.0, 1.234, 7.5)) {
            for (i in 0..6) {
                for (j in 0..8) {
                    val u = 0.02 + i * 0.16
                    val v = 0.03 + j * 0.117
                    val got = LiquidEffectMath.caustic(
                        u.toFloat(), v.toFloat(), ratio.toFloat(), time.toFloat(), 1f, params,
                    )
                    val want = refCaustic(u, v, ratio, time, 1.0, 0.1064, 0.08, 0.96, taps)
                    for (k in 0 until 4) {
                        worst = max(worst, abs(got[k] - want[k].toFloat()).toDouble())
                    }
                }
            }
        }
        assertTrue("焦散四通道最大偏差 $worst", worst < 2e-4)
    }

    @Test
    fun `合成逐像素与原版 p2 一致`() {
        val w = 13
        val h = 21
        val source = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val r = x * 255 / (w - 1)
            val g = y * 255 / (h - 1)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or ((r + g) / 2)
        }
        val taps = listOf(RefTap(0.4, 0.55, 0.3, 0.4))
        val implTaps = taps.map { LiquidEffectMath.Tap(it.u.toFloat(), it.v.toFloat(), it.radius.toFloat(), it.strength.toFloat()) }
        val params = LiquidEffectMath.Params(
            caustic = 0.1064f,
            highlights = 0.96f,
            waves = 0.08f,
            highlightColor = 0xFFE8F4,
            taps = implTaps,
        )
        val got = LiquidEffectMath.composePixels(source, w, h, params, 2.75f)
        val want = refComposite(source, w, h, 2.75, 0.1064, 0.08, 0.96, taps, 0xFFE8F4, 1.0)
        var worst = 0
        for (i in got.indices) {
            for (shift in intArrayOf(0, 8, 16)) {
                val a = (got[i] shr shift) and 0xFF
                val b = (want[i] shr shift) and 0xFF
                worst = max(worst, abs(a - b))
            }
        }
        assertTrue("合成通道最大差 $worst 级", worst <= 1)
    }

    @Test
    fun `法线场与原版 p1 归一化一致`() {
        val params = LiquidEffectMath.Params(caustic = 0.1064f, highlights = 0.96f, waves = 0.08f)
        val w = 9
        val h = 15
        val ratio = w.toFloat() / h.toFloat()
        val normals = LiquidEffectMath.normalField(w, h, ratio, 0f, params)
        var worst = 0.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val u = (x + 0.5) / w
                val v = (y + 0.5) / h
                val n = refNormal(u, v, ratio.toDouble(), 0.0, 1.0, 0.08)
                val at = (y * w + x) * 2
                worst = max(worst, abs(normals[at] - n[0].toFloat()).toDouble())
                worst = max(worst, abs(normals[at + 1] - n[1].toFloat()).toDouble())
            }
        }
        assertTrue("法线最大偏差 $worst", worst < 2e-4)
    }

    @Test
    fun `焦散强度四档取原版表`() {
        assertEquals(0.05f, LiquidEffectMath.causticStrengthFor(1), 0f)
        assertEquals(0.133f, LiquidEffectMath.causticStrengthFor(2), 0f)
        assertEquals(0.166f, LiquidEffectMath.causticStrengthFor(3), 0f)
        assertEquals(0.2f, LiquidEffectMath.causticStrengthFor(4), 0f)
        assertEquals(0.05f, LiquidEffectMath.causticStrengthFor(0), 0f)
        assertEquals(0.2f, LiquidEffectMath.causticStrengthFor(9), 0f)
    }

    @Test
    fun `默认参数取 WaterDrawConfig 真值`() {
        val p = LiquidEffectMath.paramsFor(1f, 1)
        assertEquals(0.05f, p.caustic, 1e-6f)
        assertEquals(1.2f, p.highlights, 1e-6f)
        assertEquals(0.1f, p.waves, 1e-6f)
    }
}
