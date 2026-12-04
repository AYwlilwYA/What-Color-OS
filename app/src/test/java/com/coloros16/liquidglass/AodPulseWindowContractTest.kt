package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodPulseWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 新通知点亮息屏的显示窗口：首次要求黑屏、窗口内延长、30 秒封顶、到点由调用方收回。 */
class AodPulseWindowContractTest {

    @Test
    fun firstBeginRequiresDarkScreen() {
        val window = AodPulseWindow()
        assertFalse("亮屏时首次通知不点亮", window.begin(0L, dark = false, seconds = 10))
        assertFalse(window.active())
        assertTrue(window.begin(1000L, dark = true, seconds = 10))
        assertTrue(window.active())
        assertEquals(10_000L, window.remaining(1000L))
    }

    @Test
    fun repeatWithinWindowExtends() {
        val window = AodPulseWindow()
        window.begin(0L, dark = true, seconds = 10)
        assertEquals(10_000L, window.remaining(0L))
        assertTrue("窗口内再通知直接延长，不再要求黑屏", window.begin(5000L, dark = false, seconds = 10))
        assertEquals(10_000L, window.remaining(5000L))
    }

    @Test
    fun windowCapsAtThirtySeconds() {
        val window = AodPulseWindow()
        window.begin(0L, dark = true, seconds = 15)
        assertEquals(15_000L, window.remaining(0L))
        window.begin(10_000L, dark = false, seconds = 15)
        assertEquals(15_000L, window.remaining(10_000L))
        window.begin(20_000L, dark = false, seconds = 15)
        assertEquals(10_000L, window.remaining(20_000L))
        window.begin(29_000L, dark = false, seconds = 15)
        assertEquals(1000L, window.remaining(29_000L))
    }

    @Test
    fun secondsNormalizes() {
        assertEquals(5, AodPulseWindow.seconds(5))
        assertEquals(15, AodPulseWindow.seconds(15))
        assertEquals(10, AodPulseWindow.seconds(10))
        assertEquals("非法值按默认", 10, AodPulseWindow.seconds(0))
        assertEquals("非法值按默认", 10, AodPulseWindow.seconds(7))
        assertEquals("非法值按默认", 10, AodPulseWindow.seconds(-1))
    }

    @Test
    fun remainingNeverNegative() {
        val window = AodPulseWindow()
        window.begin(0L, dark = true, seconds = 10)
        assertEquals(0L, window.remaining(10_000L))
        assertEquals(0L, window.remaining(99_999L))
    }

    @Test
    fun expiredWindowStaysActiveUntilCancel() {
        val window = AodPulseWindow()
        window.begin(0L, dark = true, seconds = 10)
        assertTrue("到点后由调用方收回，active 只看是否已开窗", window.active())
        window.cancel()
        assertFalse(window.active())
        assertEquals(0L, window.remaining(0L))
    }

    @Test
    fun cancelRequiresDarkAgain() {
        val window = AodPulseWindow()
        window.begin(0L, dark = true, seconds = 10)
        window.cancel()
        assertFalse(window.begin(20_000L, dark = false, seconds = 10))
        assertTrue(window.begin(20_000L, dark = true, seconds = 10))
        assertEquals(10_000L, window.remaining(20_000L))
    }

    @Test
    fun reactivationRestartsFromNewStart() {
        val window = AodPulseWindow()
        window.begin(0L, dark = true, seconds = 10)
        window.cancel()
        window.begin(50_000L, dark = true, seconds = 10)
        assertEquals("重新开窗按新起点算满窗，不继承旧起点", 10_000L, window.remaining(50_000L))
        window.begin(75_000L, dark = false, seconds = 15)
        assertEquals("新窗口封顶按新起点 +30s", 5000L, window.remaining(75_000L))
    }
}
