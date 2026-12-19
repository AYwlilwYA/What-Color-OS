package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockLayoutBridge
import com.coloros16.liquidglass.engine.ClockNotificationBounds
import com.coloros16.liquidglass.engine.ClockPerspective
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自绘钟几何桥：发布 / 失效 / 消费方门控。 */
class ClockLayoutBridgeTest {

    @Before
    fun reset() {
        ClockLayoutBridge.clear()
        ClockLayoutBridge.setConsumerAvailable(false)
    }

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
        assertFalse(ClockLayoutBridge.isLayoutFollowing())
        ClockLayoutBridge.markConsumed()
        assertTrue(ClockLayoutBridge.isLayoutFollowing())
        assertEquals(100f, ClockLayoutBridge.topPx(), 0f)
        assertEquals(260f, ClockLayoutBridge.bottomPx(), 0f)
        assertTrue("首次发布必须换代号", ClockLayoutBridge.generation() > before)
    }

    @Test
    fun oldOwnerCannotRemoveReplacementOrOverwriteItWithAod() {
        val old = Any()
        val current = Any()
        ClockLayoutBridge.setConsumerAvailable(true)
        assertTrue(ClockLayoutBridge.publish(100f, 260f, true, old))
        ClockLayoutBridge.markConsumed()
        val generation = ClockLayoutBridge.generation()
        assertFalse(ClockLayoutBridge.publish(110f, 260.9f, true, current))
        assertFalse(ClockLayoutBridge.clear(old))
        assertFalse(ClockLayoutBridge.publish(120f, 900f, false, old))
        assertTrue(ClockLayoutBridge.isLayoutFollowing())
        assertEquals(generation, ClockLayoutBridge.generation())
        assertTrue(ClockLayoutBridge.publish(100f, 261f, true, current))
        assertFalse(ClockLayoutBridge.isLayoutFollowing())
        assertTrue(ClockLayoutBridge.clear(current))
        assertFalse(ClockLayoutBridge.clear(current))
    }

    @Test
    fun infoAndStretchAndRotationAffectClockBottom() {
        val flat = ClockPerspective.FLAT
        assertEquals(150f, ClockNotificationBounds.halfHeight(200f, 480f, 136f, 1f, 0f, flat), 0.001f)
        assertEquals(360f, ClockNotificationBounds.halfHeight(200f, 480f, 180f, 2f, 0f, flat), 0.001f)
        assertEquals(240f, ClockNotificationBounds.halfHeight(200f, 480f, 180f, 2f, 90f, flat), 0.001f)
        val tilt = ClockPerspective.Tilt(30f, 15f)
        val expected = ClockPerspective.bounds(0f, 0f, 240f, 180f, 480f, 400f, tilt)[3]
        assertEquals(expected, ClockNotificationBounds.halfHeight(200f, 480f, 180f, 1f, 0f, tilt), 0.001f)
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
