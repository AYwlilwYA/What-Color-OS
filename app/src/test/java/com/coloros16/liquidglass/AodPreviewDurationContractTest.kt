package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.ui.aod.AodSceneCatalog
import com.coloros16.liquidglass.ui.aod.AodStyleCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/**
 * 预览自播时长与真机有效时长同口径。
 *
 * 真机锁屏↔桌面由系统泵驱动，系统只给 0..1 进度（实测 3840 名义时长在 278ms 内走完）；
 * 预览没有泵，若照样式最长轨 3840 满程自播，整条边会变成慢动作。
 * 锁屏→桌面在真机由解锁动画驱动，与三态转场表值不是同一套时长。
 */
class AodPreviewDurationContractTest {

    private val settings = EffectSettings.parse("")

    private fun previewDuration(edge: TransitionEdge): Long =
        AodSceneCatalog.previewDurationOf(AodStyleCatalog.ID_SAIL, edge, settings)

    @Test
    fun lockHomeUsesSystemUnlockDurationNotStyleLongestTrack() {
        assertEquals(
            SystemSceneMotion.SYSTEM_UNLOCK_MS,
            previewDuration(TransitionEdge.LOCK_TO_HOME),
        )
        assertEquals(
            SystemSceneMotion.durationOf(TransitionEdge.HOME_TO_LOCK),
            previewDuration(TransitionEdge.HOME_TO_LOCK),
        )
    }

    /** 解锁动画与三态转场是两套时长：预览取前者，别把转场表值当解锁节奏。 */
    @Test
    fun unlockDurationIsNotTransitionTableValue() {
        assertNotEquals(
            SystemSceneMotion.LOCK_TO_HOME_MS,
            SystemSceneMotion.SYSTEM_UNLOCK_MS,
        )
        assertNotEquals(
            SystemSceneMotion.LOCK_TO_HOME_MS,
            previewDuration(TransitionEdge.LOCK_TO_HOME),
        )
    }

    /** 阳性对照：样式最长轨仍是 3840，拿它当预览整边时长就是慢动作本身。 */
    @Test
    fun positiveControlStyleLongestTrackIsNotPreviewDuration() {
        assertEquals(3840L, AodSceneCatalog.durationOf(AodStyleCatalog.ID_SAIL, TransitionEdge.LOCK_TO_HOME))
        assertNotEquals(3840L, previewDuration(TransitionEdge.LOCK_TO_HOME))
    }

    /** 息屏四条边保持样式真值，本修复只动锁屏↔桌面。 */
    @Test
    fun aodEdgesKeepStyleDuration() {
        for (edge in listOf(
            TransitionEdge.AOD_TO_LOCK,
            TransitionEdge.LOCK_TO_AOD,
            TransitionEdge.AOD_TO_HOME,
            TransitionEdge.HOME_TO_AOD,
        )) {
            assertEquals(
                "$edge 必须仍按样式时长",
                AodSceneCatalog.durationOf(AodStyleCatalog.ID_SAIL, edge),
                previewDuration(edge),
            )
        }
    }

    /** 预览播放必须真的用新口径，否则改了引擎也没生效。 */
    @Test
    fun controllerConsumesPreviewDuration() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt").readText()
        assertTrue(
            "起播必须用 previewDurationOf",
            src.contains("AodSceneCatalog.previewDurationOf(draftId, edge, effects)"),
        )
        assertFalse(
            "阳性对照：起播用样式时长就会把 3840 当整边时长",
            src.contains("val edgeMs = AodSceneCatalog.durationOf(draftId, edge, effects)"),
        )
    }

    private fun assertTrue(message: String, value: Boolean) = org.junit.Assert.assertTrue(message, value)

    private fun assertFalse(message: String, value: Boolean) = org.junit.Assert.assertFalse(message, value)
}
