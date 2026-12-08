package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.RasterEffectMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 光栅契约：零强度恒等、周期脊、光带移动、不透明、确定性。 */
class RasterEffectMathTest {

    private fun gradient(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val r = x * 255 / (w - 1)
        val g = y * 255 / (h - 1)
        (0xFF shl 24) or (r shl 16) or (g shl 8) or ((r + g) / 2)
    }

    @Test
    fun `零强度输出原图`() {
        val src = gradient(30, 20)
        val out = RasterEffectMath.composePixels(src, 30, 20, RasterEffectMath.paramsFor(0f), 0.5f)
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `输出不透明`() {
        val src = gradient(30, 20)
        val out = RasterEffectMath.composePixels(src, 30, 20, RasterEffectMath.paramsFor(1f), 0.5f)
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `高度场随周期起伏`() {
        val peakU = 5.5f / 1080f
        val troughU = 13.5f / 1080f
        assertTrue(RasterEffectMath.height(peakU) > RasterEffectMath.height(troughU))
        assertEquals(RasterEffectMath.height(peakU), RasterEffectMath.height(peakU + 1f / 72f), 1e-4f)
    }

    /**
     * 周期数与渲染分辨率无关：原版贴图坐标取 `v_texCoord.x * 72`，
     * 半分辨率重建时脊数必须仍是一屏 72 条（否则放大回全屏会变成 30px 宽条纹）。
     */
    @Test
    fun `一屏恒 72 个脊周期`() {
        val n = 7200
        val mid = 0.3549f
        var crossings = 0
        var prev = RasterEffectMath.height(0f) - mid
        for (i in 1 until n) {
            val cur = RasterEffectMath.height(i / n.toFloat()) - mid
            if ((prev < 0f) != (cur < 0f)) crossings++
            prev = cur
        }
        assertEquals("一屏应为 72 个周期（144 次过零）", 144, crossings)
    }

    /**
     * 像素中心处的高度必须等于原版贴图的 texel 灰度（REPEAT 采样落在 texel 中心）。
     *
     * 原版 `d1_15x15.png` 单行灰度：31,56,88,123,152,170,170,153,125,91,58,32,16,11,16（12 行一致）。
     */
    @Test
    fun `像素中心高度等于原版贴图灰度`() {
        val expected = intArrayOf(31, 56, 88, 123, 152, 170, 170, 153, 125, 91, 58, 32, 16, 11, 16)
        for (i in expected.indices) {
            val u = (i + 0.5f) / 1080f
            assertEquals(
                "第 $i 个 texel",
                expected[i] / 255f,
                RasterEffectMath.height(u),
                1e-4f,
            )
        }
    }

    /** 法线中心差分必须复现原版贴图的阶梯导数（灰度差的一半再归一，峰值 33.5/255）。 */
    @Test
    fun `法线中心差分复现贴图阶梯导数`() {
        val width = 1080
        val expected = floatArrayOf(
            20f, 28.5f, 33.5f, 32f, 23.5f, 9f, -8.5f, -22.5f,
            -31f, -33.5f, -29.5f, -21f, -10.5f, 0f, 10f,
        )
        for (i in expected.indices) {
            val u = (i + 0.5f) / width
            val dx = (RasterEffectMath.height(u + 1f / width) - RasterEffectMath.height(u - 1f / width)) * 0.5f
            assertEquals("第 $i 个 texel 的中心差分", expected[i] / 255f, dx, 1e-4f)
        }
    }

    @Test
    fun `光带随进度移动`() {
        val src = gradient(40, 20)
        val p = RasterEffectMath.paramsFor(1f)
        val left = RasterEffectMath.composePixels(src, 40, 20, p, 0.2f)
        val right = RasterEffectMath.composePixels(src, 40, 20, p, 0.8f)
        assertTrue(!left.contentEquals(right))
    }

    @Test
    fun `强度越大变化越大`() {
        val src = gradient(40, 20)
        fun drift(s: Float): Long {
            val out = RasterEffectMath.composePixels(src, 40, 20, RasterEffectMath.paramsFor(s), 0.5f)
            var sum = 0L
            for (i in out.indices) {
                sum += kotlin.math.abs((out[i] and 0xFF) - (src[i] and 0xFF))
            }
            return sum
        }
        assertTrue(drift(1f) > drift(0.3f))
        assertTrue(drift(0.3f) > 0L)
    }


    /**
     * 原版 `pMask = smoothstep(...) * u_Alpha` ⇒ 图层不透明度同时缩放折射/色散/阴影，
     * 不是只改输出 alpha。半不透明度的带内变化量应约为满不透明度的一半。
     */
    @Test
    fun `图层不透明度缩放带内效果`() {
        val w = 240
        val h = 40
        val src = gradient(w, h)
        val p = RasterEffectMath.paramsFor(1f)
        fun drift(a: Float): Long {
            val out = RasterEffectMath.composePixels(src, w, h, p, 0.5f, a)
            var sum = 0L
            for (i in out.indices) sum += kotlin.math.abs((out[i] and 0xFF) - (src[i] and 0xFF))
            return sum
        }
        val full = drift(1f)
        val half = drift(0.5f)
        assertTrue("满不透明度应有变化", full > 0L)
        assertTrue("半不透明度效果量 $half 应小于满 $full", half < full)
        assertTrue("半不透明度效果量 $half 应约为满 $full 的一半", half in (full * 0.3).toLong()..(full * 0.75).toLong())
        val out = RasterEffectMath.composePixels(src, w, h, p, 0.5f, 0.5f)
        assertEquals(127, out[0] ushr 24)
    }

    @Test
    fun `双图按进度A沿x混合`() {
        val w = 40
        val h = 20
        val red = IntArray(w * h) { 0xFFFF0000.toInt() }
        val blue = IntArray(w * h) { 0xFF0000FF.toInt() }
        val p = RasterEffectMath.paramsFor(0f)
        val mid = (h / 2) * w + w / 2
        val at0 = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 0f, 0f)
        val at1 = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 1f, 0f)
        assertEquals(0xFF, (at0[mid] shr 16) and 0xFF)
        assertEquals(0x00, at0[mid] and 0xFF)
        assertEquals(0x00, (at1[mid] shr 16) and 0xFF)
        assertEquals(0xFF, at1[mid] and 0xFF)
    }

    @Test
    fun `方向翻转交换AB分界两侧`() {
        val w = 40
        val h = 20
        val red = IntArray(w * h) { 0xFFFF0000.toInt() }
        val blue = IntArray(w * h) { 0xFF0000FF.toInt() }
        val p = RasterEffectMath.paramsFor(0f)
        val normal = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 0.5f, 0f)
        val flipped = RasterEffectMath.composePixels(red, w, h, p, 0.5f, 1f, blue, 0.5f, 1f)
        val row = h / 2 * w
        val left = row + 2
        val right = row + w - 3
        // 不翻转：左侧 B（蓝）、右侧 A（红）；翻转后左右互换
        assertEquals(0x00, (normal[left] shr 16) and 0xFF)
        assertEquals(0xFF, (normal[right] shr 16) and 0xFF)
        assertEquals(0xFF, (flipped[left] shr 16) and 0xFF)
        assertEquals(0x00, (flipped[right] shr 16) and 0xFF)
    }

    @Test
    fun `派生第二图只做轻微色调偏移`() {
        val src = gradient(40, 20)
        val variant = RasterEffectMath.toneVariant(src, 40, 20)
        assertEquals(src.size, variant.size)
        var maxDiff = 0
        for (i in src.indices) {
            val dr = kotlin.math.abs(((variant[i] shr 16) and 0xFF) - ((src[i] shr 16) and 0xFF))
            maxDiff = maxOf(maxDiff, dr)
        }
        assertTrue("色调偏移保持轻微", maxDiff <= 24)
        assertTrue("不是恒等变换", !src.contentEquals(variant))
    }

    /**
     * 参数真值：原版 `raster/bean/Draw1Configure` 缺省即运行值
     * （`X3/d.java` 先填 3.0/0.045/0.5/1.0/1.0/0.03/1.0/0.3/0.3 再用该配置逐项覆盖）。
     */
    @Test
    fun `参数取原版 Draw1Configure 缺省`() {
        val p = RasterEffectMath.paramsFor(1f)
        assertEquals(3.0f, p.bumpScale, 1e-6f)
        assertEquals(0.04f, p.refractionScale, 1e-6f)
        assertEquals(0.03f, p.dispersionFactor, 1e-6f)
        assertEquals(0.03f, p.shadowStrength, 1e-6f)
        assertEquals(0.8f, p.transWidth, 1e-6f)
        assertEquals(0.4f, p.alphaTransWidth, 1e-6f)
        assertEquals(0.8f, p.maskTransWidth, 1e-6f)
    }

    /** 强度只缩效果量，过渡带几何不随强度变。 */
    @Test
    fun `强度不改变过渡带几何`() {
        val low = RasterEffectMath.paramsFor(0.2f)
        val high = RasterEffectMath.paramsFor(1f)
        assertEquals(low.transWidth, high.transWidth, 1e-6f)
        assertEquals(low.alphaTransWidth, high.alphaTransWidth, 1e-6f)
        assertEquals(low.maskTransWidth, high.maskTransWidth, 1e-6f)
        assertEquals(low.bumpScale, high.bumpScale, 1e-6f)
        assertTrue(high.refractionScale > low.refractionScale)
    }

    /**
     * 高度场标定：原版 `d1_15x15.png` 单周期 15 列、灰度 10..171（归一 0.039..0.671），
     * 中心差分 `(right-left)*0.5` 极值 0.1314。合成脊必须同量级，
     * 否则法线强度、进而折射位移整体偏强/偏弱。
     */
    @Test
    fun `合成脊梯度与原版栅格贴图一致`() {
        val width = 1080
        val du = 1f / RasterEffectMath.DESIGN_WIDTH_PX
        var peak = 0f
        for (x in 0 until width) {
            val u = (x + 0.5f) / width
            val dx = (RasterEffectMath.height(u + du) - RasterEffectMath.height(u - du)) * 0.5f
            peak = maxOf(peak, kotlin.math.abs(dx))
        }
        assertTrue("中心差分极值 $peak 应贴近原版贴图的 0.1314", peak in 0.125f..0.140f)
    }

    /**
     * 位移量级：1080 宽下带心峰值位移应为原版 `normal * 0.04 * mask` 的量级（~16px），
     * 不是此前自拟参数下的个位数像素（等于看不出效果）。
     */
    @Test
    fun `峰值折射位移达到原版量级`() {
        val width = 1080
        val p = RasterEffectMath.paramsFor(1f)
        var peak = 0f
        for (x in 0 until width) {
            val u = (x + 0.5f) / width
            val mask = RasterEffectMath.band(u, 0.5f, p.transWidth, p.maskTransWidth)
            val shift = RasterEffectMath.normalX(u, p.bumpScale) * p.refractionScale * mask
            peak = maxOf(peak, kotlin.math.abs(shift) * width)
        }
        assertTrue("峰值位移 ${peak}px 应在 14..19px（原版量级）", peak in 14f..19f)
    }

    /**
     * 静止态：光栅图集静置进度 0 ⇒ progressM=1、progressA=0，
     * 遮罩窗口落在屏幕外 ⇒ 不折射不压暗，只显示首图（与 alive 静置无光栅一致）。
     */
    @Test
    fun `静止进度不产生可见光栅`() {
        val w = 120
        val h = 40
        val src = gradient(w, h)
        val frame = com.coloros16.liquidglass.engine.effect.RasterGallery.frame(0f, 3)
        val out = RasterEffectMath.composePixels(
            src, w, h, RasterEffectMath.paramsFor(1f),
            frame.progressM, 1f, null, frame.progressA, frame.direction,
        )
        assertTrue("静止态必须与原图逐像素相同", src.contentEquals(out))
    }

    @Test
    fun `同输入同输出`() {
        val src = gradient(40, 20)
        val p = RasterEffectMath.paramsFor(0.8f)
        val a = RasterEffectMath.composePixels(src, 40, 20, p, 0.4f)
        val b = RasterEffectMath.composePixels(src, 40, 20, p, 0.4f)
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `纯色图低画质与全画质一致`() {
        val w = 40
        val h = 20
        val flat = IntArray(w * h) { (0xFF shl 24) or (120 shl 16) or (80 shl 8) or 40 }
        val p = RasterEffectMath.paramsFor(1f)
        val full = RasterEffectMath.composePixels(flat, w, h, p, 0.5f)
        val low = RasterEffectMath.composePixels(flat, w, h, p, 0.5f, lowQuality = true)
        assertTrue("纯色下色散无差异", full.contentEquals(low))
        assertTrue(low.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `低画质跳过色散且全画质保留色散`() {
        val w = 240
        val h = 48
        val src = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            (0xFF shl 24) or (((x * 37 + y * 91) % 256) shl 16) or
                (((x * 13 + y * 57) % 256) shl 8) or ((x * 7 + y * 29) % 256)
        }
        val p = RasterEffectMath.paramsFor(1f).copy(dispersionFactor = 3f)
        val full = RasterEffectMath.composePixels(src, w, h, p, 0.5f)
        val low = RasterEffectMath.composePixels(src, w, h, p, 0.5f, lowQuality = true)
        assertTrue("低画质更快路径应有像素差异", !full.contentEquals(low))
    }

    @Test
    fun `列预计算后单图与双图终点一致`() {
        val w = 60
        val h = 24
        val a = gradient(w, h)
        val b = IntArray(w * h) { (0xFF shl 24) or (10 shl 16) or (200 shl 8) or 30 }
        val p = RasterEffectMath.paramsFor(0.6f)
        val same = RasterEffectMath.composePixels(a, w, h, p, 0.5f, sourceB = a)
        val plain = RasterEffectMath.composePixels(a, w, h, p, 0.5f)
        assertTrue("显式同一图与缺省同图等价", same.contentEquals(plain))
        val mixed = RasterEffectMath.composePixels(a, w, h, p, 0.5f, sourceB = b)
        assertTrue("真双图与单图不同", !mixed.contentEquals(plain))
    }
}
