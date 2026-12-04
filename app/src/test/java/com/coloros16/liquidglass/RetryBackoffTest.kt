package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.RetryBackoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 失败退避件契约：间隔随连续失败指数增长、封顶后不再增长、无需等待时为零。
 */
class RetryBackoffTest {

    @Test
    fun noFailNeedNoWait() {
        assertEquals(0L, RetryBackoff.delayMs(0))
        assertEquals(0L, RetryBackoff.delayMs(-3))
    }

    @Test
    fun firstFailWaitsBase() {
        assertEquals(500L, RetryBackoff.delayMs(1))
    }

    @Test
    fun eachAdditionalFailDoubles() {
        assertEquals(1000L, RetryBackoff.delayMs(2))
        assertEquals(2000L, RetryBackoff.delayMs(3))
        assertEquals(4000L, RetryBackoff.delayMs(4))
    }

    @Test
    fun cappedAfterCapReached() {
        assertEquals(8000L, RetryBackoff.delayMs(5))
        assertEquals(8000L, RetryBackoff.delayMs(60))
        assertEquals(8000L, RetryBackoff.delayMs(Int.MAX_VALUE))
    }

    @Test
    fun customBaseAndCapRespected() {
        assertEquals(1000L, RetryBackoff.delayMs(1, baseMs = 1000L, capMs = 3000L))
        assertEquals(3000L, RetryBackoff.delayMs(9, baseMs = 1000L, capMs = 3000L))
    }

    @Test
    fun neverDecreases() {
        var previous = 0L
        for (fails in 1..20) {
            val delay = RetryBackoff.delayMs(fails)
            assertTrue("第 $fails 次退避 $delay 不应小于上一次 $previous", delay >= previous)
            previous = delay
        }
    }
}
