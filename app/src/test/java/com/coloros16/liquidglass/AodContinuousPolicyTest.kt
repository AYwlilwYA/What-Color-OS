package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodContinuousPolicy
import com.coloros16.liquidglass.engine.SystemSceneMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 连续息屏策略：接管条件、窗口时长、窗口末状态。
 *
 * 系统在本机只给 500ms 亮屏窗口，窗口一过先关屏再点息屏 ⇒ 中间纯黑；
 * 策略必须保证窗口至少盖住一条锁屏→息屏边，且窗口末直接请求息屏。
 */
class AodContinuousPolicyTest {
    @Test fun timedOutKeyguardNeedsBothDisplayGatesAndLiveDream() {
        for (type in 0..6) for (flags in 0..15) {
            assertEquals(type == 1 && flags == 15, AodContinuousPolicy.recoverTimeout(
                type, flags and 1 != 0, flags and 2 != 0, flags and 4 != 0, flags and 8 != 0))
        }
    }


    @Test
    fun takesOverOnlyWhenStageIsOnAndNotReshow() {
        assertTrue(
            "门开 + 正常息屏 + 不是重显才接管",
            AodContinuousPolicy.takesOver(
                continuous = true, reshow = false, reason = AodContinuousPolicy.REASON_NORMAL,
            ),
        )
        assertFalse(
            "舞台门关不接管",
            AodContinuousPolicy.takesOver(
                continuous = false, reshow = false, reason = AodContinuousPolicy.REASON_NORMAL,
            ),
        )
        assertFalse(
            "重显息屏（不是新一次灭屏）不接管",
            AodContinuousPolicy.takesOver(
                continuous = true, reshow = true, reason = AodContinuousPolicy.REASON_NORMAL,
            ),
        )
    }

    @Test
    fun workshopAndPanoramicKeepSystemBehaviour() {
        for (reason in listOf(
            "PROCESS_TYPE_WORKSHOP_DIMMING",
            "PROCESS_TYPE_WORKSHOP_OFF_AFTER_DREAMING",
            "PROCESS_TYPE_PANORAMIC_AOD",
            null,
        )) {
            assertFalse(
                "reason=$reason 有自己的蒙层/显示策略，不许接管",
                AodContinuousPolicy.takesOver(continuous = true, reshow = false, reason = reason),
            )
        }
    }

    @Test
    fun windowCoversTheLockToAodEdge() {
        val w = AodContinuousPolicy.windowMs(SystemSceneMotion.LOCK_TO_AOD_MS)
        assertTrue("窗口必须盖住整条边", w >= SystemSceneMotion.LOCK_TO_AOD_MS)
        assertTrue("窗口必须比系统 500ms 长，否则黑屏段照旧", w > AodContinuousPolicy.SYSTEM_WINDOW_MS)
        assertTrue("窗口要放得进系统 5000ms 上限", AodContinuousPolicy.windowFits(w))
    }

    @Test
    fun shortEdgeStillGetsSystemWindowPlusMargin() {
        assertEquals(
            AodContinuousPolicy.SYSTEM_WINDOW_MS + AodContinuousPolicy.WINDOW_MARGIN_MS,
            AodContinuousPolicy.windowMs(0L),
        )
    }

    @Test
    fun normalMaskRequiresActiveVisibleAod() {
        assertTrue(AodContinuousPolicy.afterNormalMask(0, true, true, true))
        for (type in listOf(-1, 1, 2, 3)) {
            assertFalse(AodContinuousPolicy.afterNormalMask(type, true, true, true))
        }
        assertFalse(AodContinuousPolicy.afterNormalMask(0, false, true, true))
        assertFalse(AodContinuousPolicy.afterNormalMask(0, true, false, true))
        assertFalse(AodContinuousPolicy.afterNormalMask(0, true, true, false))
    }

    @Test
    fun windowEndGoesStraightToDoze() {
        assertEquals(
            "窗口末必须直接进息屏，关屏（1）就是黑屏段的来源",
            AodContinuousPolicy.STATE_DOZE,
            AodContinuousPolicy.stateAtWindowEnd(),
        )
    }
}
