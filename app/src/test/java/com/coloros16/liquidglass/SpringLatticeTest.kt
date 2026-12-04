package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.SpringLattice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 液态弹簧格子契约：网格比例、触摸起振、边界固定、衰减、蒙版、位移上限。 */
class SpringLatticeTest {

    private fun stepSeconds(l: SpringLattice, seconds: Float) {
        var t = 0f
        while (t < seconds) {
            l.step(1f / 60f)
            t += 1f / 60f
        }
    }

    @Test
    fun `竖屏取二十列`() {
        val l = SpringLattice(1080, 2376)
        assertEquals(20, l.cols)
        assertTrue(l.rows in 43..45)
        assertEquals((l.rows + 1) * (l.cols + 1), l.nodeCount)
    }

    @Test
    fun `横屏取二十行`() {
        val l = SpringLattice(2376, 1080)
        assertEquals(20, l.rows)
        assertTrue(l.cols in 43..45)
    }

    @Test
    fun `静止时没有位移`() {
        val l = SpringLattice(540, 1188)
        stepSeconds(l, 0.5f)
        assertEquals(0f, l.maxAbsDisplacement(), 1e-6f)
    }

    @Test
    fun `触摸后起振且边界恒零`() {
        val l = SpringLattice(540, 1188)
        l.touch(0f, 0f, SpringLattice.TOUCH_IMPULSE_X, SpringLattice.TOUCH_IMPULSE_Y)
        l.step(1f / 60f)
        assertTrue("中心应被压下", l.maxAbsDisplacement() > 0f)
        for (x in 0..l.cols) {
            assertEquals(0f, l.displacementXAt(l.index(x, 0)), 1e-6f)
            assertEquals(0f, l.displacementYAt(l.index(x, l.rows)), 1e-6f)
        }
        for (y in 0..l.rows) {
            assertEquals(0f, l.displacementXAt(l.index(0, y)), 1e-6f)
            assertEquals(0f, l.displacementYAt(l.index(l.cols, y)), 1e-6f)
        }
    }

    @Test
    fun `位移随时间衰减`() {
        val l = SpringLattice(540, 1188)
        l.touch(0.2f, -0.3f, SpringLattice.TOUCH_IMPULSE_X, SpringLattice.TOUCH_IMPULSE_Y)
        stepSeconds(l, 0.1f)
        val early = l.maxAbsDisplacement()
        stepSeconds(l, 1.5f)
        val late = l.maxAbsDisplacement()
        assertTrue("应衰减", late < early)
        stepSeconds(l, 3f)
        assertTrue("最终趋近零", l.maxAbsDisplacement() < 1e-4f)
    }

    @Test
    fun `位移不超过上限`() {
        val l = SpringLattice(540, 1188)
        repeat(12) { l.touch(0f, 0f, 0.5f, -0.5f) }
        stepSeconds(l, 0.2f)
        assertTrue(l.maxAbsDisplacement() <= l.maxDisplacement + 1e-5f)
    }

    @Test
    fun `蒙版权重长度不符忽略`() {
        val l = SpringLattice(540, 1188)
        l.setWeights(FloatArray(3))
        l.accelerate(0.01f, 0f)
        l.step(1f / 60f)
        assertTrue("仍按默认边缘权重起振", l.maxAbsDisplacement() > 0f)
    }

    @Test
    fun `全零蒙版不产生运动`() {
        val l = SpringLattice(540, 1188)
        l.setWeights(FloatArray(l.nodeCount))
        l.accelerate(0.05f, 0.05f)
        l.step(1f / 60f)
        assertEquals(0f, l.maxAbsDisplacement(), 1e-6f)
    }

    @Test
    fun `同输入同输出`() {
        val a = SpringLattice(540, 1188)
        val b = SpringLattice(540, 1188)
        a.touch(0.1f, 0.2f, 0.018f, -0.08f)
        b.touch(0.1f, 0.2f, 0.018f, -0.08f)
        a.step(1f / 60f)
        b.step(1f / 60f)
        assertEquals(a.maxAbsDisplacement(), b.maxAbsDisplacement(), 1e-6f)
    }

    @Test
    fun `位移场可插值取值`() {
        val l = SpringLattice(540, 1188)
        l.touch(0f, 0f, 0.018f, -0.08f)
        l.step(1f / 60f)
        val out = FloatArray(2)
        l.displacementAt(0.5f, 0.5f, out)
        assertTrue("中心附近应有非零位移", out[0] != 0f || out[1] != 0f)
        l.displacementAt(0f, 0f, out)
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(0f, out[1], 1e-6f)
    }

    @Test
    fun `快照不随网格继续推进`() {
        val l = SpringLattice(540, 1188)
        l.touch(0f, 0f, SpringLattice.TOUCH_IMPULSE_X, SpringLattice.TOUCH_IMPULSE_Y)
        l.step(1f / 60f)
        val frozen = l.snapshot()
        val before = FloatArray(2)
        frozen.displacementAt(0.5f, 0.5f, before)
        stepSeconds(l, 0.05f)
        val after = FloatArray(2)
        frozen.displacementAt(0.5f, 0.5f, after)
        assertEquals(before[0], after[0], 1e-6f)
        assertEquals(before[1], after[1], 1e-6f)
        val live = FloatArray(2)
        l.displacementAt(0.5f, 0.5f, live)
        assertTrue("活网格应已变化", live[1] != before[1])
    }
}
