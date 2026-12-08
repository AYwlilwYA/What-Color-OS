package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.edit.ElementOffset
import com.coloros16.liquidglass.engine.edit.ElementOffsetTimeline
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 元素偏移边内插值契约：端点必须与静止帧逐值相等。
 *
 * 治的缺陷是落位帧只叠基值不叠偏移 ⇒ 边内 0.584 落位跳回 0.5（hook 第543轮实锤）。
 * 预览与 hook 共用同一份，这里把端点等式钉死。
 */
class ElementOffsetTimelineTest {

    private val edges = TransitionEdge.entries.toList()

    private val aod = ElementOffset(0.0835f, 0.0176f)
    private val lock = ElementOffset(0.0650f, 0.0220f)
    private val home = ElementOffset.ZERO

    private fun offsetOf(state: SceneState): ElementOffset = when (state) {
        SceneState.AOD -> aod
        SceneState.LOCK -> lock
        SceneState.HOME -> home
    }

    /** 边起点等于 from 静止值、终点等于 to 静止值：落位那帧不横跳。 */
    @Test
    fun endpointsMatchStaticStates() {
        for (edge in edges) {
            assertEquals("$edge t=0", offsetOf(edge.from), ElementOffsetTimeline.along(edge, 0f, edge.from, ::offsetOf))
            assertEquals("$edge t=1", offsetOf(edge.to), ElementOffsetTimeline.along(edge, 1f, edge.to, ::offsetOf))
        }
    }

    /** 越界 t 按端点夹取，不得外推。 */
    @Test
    fun outsideUnitRangeClampsToEndpoints() {
        for (edge in edges) {
            assertEquals(offsetOf(edge.from), ElementOffsetTimeline.along(edge, -2f, edge.from, ::offsetOf))
            assertEquals(offsetOf(edge.to), ElementOffsetTimeline.along(edge, 3f, edge.from, ::offsetOf))
        }
    }

    /** 静止态直接取该态值，不走曲线。 */
    @Test
    fun staticStateReadsItsOwnOffset() {
        for (state in SceneState.entries) {
            assertEquals(offsetOf(state), ElementOffsetTimeline.along(null, 0.4f, state, ::offsetOf))
        }
    }

    /** 两端相同则恒等，避免无谓插值引入浮点抖动。 */
    @Test
    fun equalEndpointsStayConstant() {
        for (t in floatArrayOf(0f, 0.37f, 1f)) {
            assertEquals(aod, ElementOffsetTimeline.along(TransitionEdge.AOD_TO_LOCK, t, SceneState.AOD) { aod })
        }
    }

    /** 阳性对照：只叠静止值、边内不插值的旧口径在中段与插值口径必然不同。 */
    @Test
    fun positiveControlStepRuleDiffersMidEdge() {
        val mid = ElementOffsetTimeline.along(TransitionEdge.AOD_TO_LOCK, 0.5f, SceneState.AOD, ::offsetOf)
        assertNotEquals("中段必须真的在两端之间", aod, mid)
        assertNotEquals(lock, mid)
        val between = mid.dx in minOf(aod.dx, lock.dx)..maxOf(aod.dx, lock.dx)
        assertTrue("横向必须落在两端区间内", between)
    }

    /** 曲线单调：LOCK→HOME 偏移从锁屏值收到 0，dx 单调递减。 */
    @Test
    fun progressIsMonotonic() {
        var prev = Float.POSITIVE_INFINITY
        for (i in 0..20) {
            val t = i / 20f
            val v = ElementOffsetTimeline.along(TransitionEdge.LOCK_TO_HOME, t, SceneState.LOCK, ::offsetOf).dx
            assertTrue("t=$t 必须递减", v <= prev + 1e-6f)
            prev = v
        }
        assertEquals(0f, prev, 1e-6f)
    }
}
