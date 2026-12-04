package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockPerspective
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3D 透视矩阵：正对为恒等、中心不动、倾角方向与视距夹紧。 */
class ClockPerspectiveTest {

    private fun m(tilt: ClockPerspective.Tilt, w: Float = 600f, h: Float = 200f) =
        ClockPerspective.matrix(w, h, tilt)

    @Test
    fun `正对屏幕为恒等矩阵`() {
        val values = m(ClockPerspective.FLAT)
        val expect = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        for (i in expect.indices) assertEquals(expect[i], values[i], 1e-6f)
    }

    @Test
    fun `视距不改变正对画面`() {
        val values = m(ClockPerspective.Tilt(distance = 6f))
        assertEquals(1f, values[0], 1e-6f)
        assertEquals(1f, values[4], 1e-6f)
        assertEquals(0f, values[6], 1e-6f)
        assertEquals(0f, values[7], 1e-6f)
    }

    @Test
    fun `中心点在任意倾角下保持不动`() {
        val tilts = listOf(
            ClockPerspective.Tilt(rotateXDeg = 30f),
            ClockPerspective.Tilt(rotateYDeg = -40f),
            ClockPerspective.Tilt(rotateXDeg = 22f, rotateYDeg = 35f, distance = 1.6f),
        )
        for (tilt in tilts) {
            val p = ClockPerspective.project(0f, 0f, 600f, 200f, tilt)
            assertEquals(0f, p[0], 1e-4f)
            assertEquals(0f, p[1], 1e-4f)
        }
    }

    @Test
    fun `正偏航让右侧后仰`() {
        val tilt = ClockPerspective.Tilt(rotateYDeg = 30f)
        val left = ClockPerspective.project(-300f, 0f, 600f, 200f, tilt)
        val right = ClockPerspective.project(300f, 0f, 600f, 200f, tilt)
        assertTrue("右侧应更靠近中心", kotlin.math.abs(right[0]) < kotlin.math.abs(left[0]))
    }

    @Test
    fun `正俯仰让上边后仰`() {
        val tilt = ClockPerspective.Tilt(rotateXDeg = 30f)
        val top = ClockPerspective.project(0f, -100f, 600f, 200f, tilt)
        val bottom = ClockPerspective.project(0f, 100f, 600f, 200f, tilt)
        assertTrue("上边应更靠近中心", kotlin.math.abs(top[1]) < kotlin.math.abs(bottom[1]))
    }

    @Test
    fun `无俯仰时水平中线不动`() {
        val tilt = ClockPerspective.Tilt(rotateYDeg = 25f)
        for (y in listOf(-100f, -20f, 0f, 20f, 100f)) {
            val p = ClockPerspective.project(0f, y, 600f, 200f, tilt)
            assertEquals("中轴 x=0 不横移", 0f, p[0], 1e-4f)
            assertEquals("无俯仰时纵向不缩放", y, p[1], 1e-3f)
        }
    }

    @Test
    fun `无偏航时横向中线不动`() {
        val tilt = ClockPerspective.Tilt(rotateXDeg = 25f)
        for (x in listOf(-300f, -50f, 0f, 50f, 300f)) {
            val p = ClockPerspective.project(x, 0f, 600f, 200f, tilt)
            assertEquals("中轴 y=0 不纵移", 0f, p[1], 1e-4f)
            assertEquals("无偏航时横向不缩放", x, p[0], 1e-3f)
        }
    }

    @Test
    fun `角度与视距都被夹紧且四角分母为正`() {
        val extreme = ClockPerspective.Tilt(rotateXDeg = 200f, rotateYDeg = -200f, distance = 0.01f)
        val t = extreme.sanitized()
        assertEquals(ClockPerspective.MAX_ANGLE_DEG, t.rotateXDeg, 1e-6f)
        assertEquals(-ClockPerspective.MAX_ANGLE_DEG, t.rotateYDeg, 1e-6f)
        assertEquals(ClockPerspective.MIN_DISTANCE, t.distance, 1e-6f)
        val values = m(extreme)
        for (x in listOf(-300f, 300f)) {
            for (y in listOf(-100f, 100f)) {
                val w = values[6] * x + values[7] * y + values[8]
                assertTrue("角点投影分母必须为正", w > 0.01f)
            }
        }
    }

    @Test
    fun `零倾角标记为恒等`() {
        assertTrue(ClockPerspective.FLAT.identity)
        assertFalse(ClockPerspective.Tilt(rotateXDeg = 1f).identity)
    }
}
