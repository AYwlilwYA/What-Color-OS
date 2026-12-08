package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockLayoutBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自绘钟几何桥：发布 / 失效 / 消费方门控。 */
class ClockLayoutBridgeTest {

    @Test
    fun freshBridgeIsInactiveAndNotFollowing() {
        ClockLayoutBridge.clear()
        ClockLayoutBridge.setConsumerAvailable(false)
        assertFalse(ClockLayoutBridge.isActive())
        assertFalse(ClockLayoutBridge.isLayoutFollowing())
        assertEquals(0f, ClockLayoutBridge.bottomPx(), 0f)
    }

    @Test
    fun publishPutsGeometryAndMarksActive() {
        ClockLayoutBridge.setConsumerAvailable(true)
        val before = ClockLayoutBridge.generation()
        ClockLayoutBridge.publish(100f, 260f, true)
        assertTrue(ClockLayoutBridge.isActive())
        assertTrue(ClockLayoutBridge.isLayoutFollowing())
        assertEquals(100f, ClockLayoutBridge.topPx(), 0f)
        assertEquals(260f, ClockLayoutBridge.bottomPx(), 0f)
        assertTrue("每次发布必须换代号", ClockLayoutBridge.generation() > before)
    }

    @Test
    fun publishWithoutConsumerDoesNotClaimFollowing() {
        ClockLayoutBridge.setConsumerAvailable(false)
        ClockLayoutBridge.publish(100f, 260f, true)
        assertTrue(ClockLayoutBridge.isActive())
        assertFalse("hook 未装时不能撤安全线", ClockLayoutBridge.isLayoutFollowing())
    }

    @Test
    fun lockFaceFlagGatesLayoutParticipation() {
        ClockLayoutBridge.setConsumerAvailable(true)
        ClockLayoutBridge.publish(100f, 260f, false)
        assertTrue("息屏几何仍在画", ClockLayoutBridge.isActive())
        assertFalse("息屏面不得参与锁屏布局", ClockLayoutBridge.isLockFace())
        ClockLayoutBridge.publish(100f, 260f, true)
        assertTrue(ClockLayoutBridge.isLockFace())
        ClockLayoutBridge.clear()
        assertFalse("交回后锁屏面标记必须清", ClockLayoutBridge.isLockFace())
    }

    @Test
    fun clearDropsGeometryAndFollowing() {
        ClockLayoutBridge.setConsumerAvailable(true)
        ClockLayoutBridge.publish(100f, 260f, true)
        ClockLayoutBridge.clear()
        assertFalse(ClockLayoutBridge.isActive())
        assertFalse(ClockLayoutBridge.isLayoutFollowing())
        assertEquals(0f, ClockLayoutBridge.bottomPx(), 0f)
    }

    @Test
    fun invalidGeometryFallsBackToClear() {
        ClockLayoutBridge.setConsumerAvailable(true)
        ClockLayoutBridge.publish(100f, 260f, true)
        ClockLayoutBridge.publish(Float.NaN, 260f, true)
        assertFalse("NaN 必须按交回处理", ClockLayoutBridge.isActive())
        ClockLayoutBridge.publish(300f, 260f, true)
        assertFalse("底边不高于顶边时按交回处理", ClockLayoutBridge.isActive())
        ClockLayoutBridge.publish(0f, 0f, false)
        assertFalse(ClockLayoutBridge.isActive())
    }
}
