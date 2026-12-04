package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ExitFadeState
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 退出淡出状态必须按层隔离：同进程舞台层与覆盖窗口层并存，共用一份会把对方复位。
 */
class ExitFadeStateTest {

    @Test
    fun twoInstancesDoNotShareProgress() {
        val a = ExitFadeState()
        val b = ExitFadeState()

        a.edge = TransitionEdge.AOD_TO_LOCK
        a.alpha = 0.5f
        a.atMs = 1000L
        a.prevTarget = 0.5f
        a.calm = 2
        a.active = true

        assertNull("另一层不得看到本层的边", b.edge)
        assertEquals("另一层必须仍从满不透明起", 1f, b.alpha, 1e-6f)
        assertEquals("另一层不得继承时刻", 0L, b.atMs)
        assertEquals("另一层不得继承目标", 1f, b.prevTarget, 1e-6f)
        assertEquals("另一层不得继承收敛计数", 0, b.calm)
        assertFalse("另一层不得被标成淡出中", b.active)
    }

    @Test
    fun resetClearsEverything() {
        val s = ExitFadeState()
        s.edge = TransitionEdge.AOD_TO_HOME
        s.alpha = 0.2f
        s.atMs = 1234L
        s.prevTarget = 0.1f
        s.calm = 3
        s.active = true
        s.reset()

        assertNull(s.edge)
        assertEquals(1f, s.alpha, 1e-6f)
        assertEquals(0L, s.atMs)
        assertEquals(1f, s.prevTarget, 1e-6f)
        assertEquals(0, s.calm)
        assertFalse("整组复位必须清掉淡出中标志", s.active)
    }

    @Test
    fun clearFrameOnlyDropsActive() {
        val s = ExitFadeState()
        s.edge = TransitionEdge.AOD_TO_LOCK
        s.alpha = 0.4f
        s.atMs = 900L
        s.prevTarget = 0.3f
        s.calm = 1
        s.active = true

        s.clearFrame()

        assertFalse(s.active)
        assertEquals("清帧不得动追赶进度", TransitionEdge.AOD_TO_LOCK, s.edge)
        assertEquals(0.4f, s.alpha, 1e-6f)
        assertEquals(900L, s.atMs)
        assertEquals(0.3f, s.prevTarget, 1e-6f)
        assertEquals(1, s.calm)
    }

    @Test
    fun activeIsPerInstance() {
        val a = ExitFadeState()
        val b = ExitFadeState()
        a.active = true
        assertTrue(a.active)
        assertFalse("同帧另一层不得被连带标成淡出中", b.active)
        b.active = true
        a.clearFrame()
        assertTrue("清自己的帧不得清掉另一层", b.active)
    }
}
