package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 撤层必须把系统时钟交回：息屏期压掉的锁屏钟不还原，锁上就是一块没有时钟的界面。
 */
class StageHandBackTest {

    private val hook =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    @Test
    fun helperRestoresEveryHiddenSurface() {
        val at = hook.indexOf("private fun handBackSystemContent(layer: AodTransitionLayer)")
        assertTrue("交回助手必须存在", at >= 0)
        val body = hook.substring(at).substringBefore("\n    }")
        for (need in listOf(
            "bindSelfClock(null)",
            "removeLockClockGuard(layer)",
            "syncSystemAodContent(layer, active = false, forceRestore = true)",
            "syncLockClockHidden(layer, active = false, forceRestore = true)",
            "restoreHiddenLockClocks()",
        )) {
            assertTrue("交回助手必须还原 $need", body.contains(need))
        }
    }

    @Test
    fun staticLockWithoutStyleWorldHandsBack() {
        val at = hook.indexOf("private fun applyStatic(layer: AodTransitionLayer)")
        assertTrue("找不到静止落位", at >= 0)
        val body = hook.substring(at).substringBefore("private fun prewarmOverlayStage")
        val gate = body.indexOf("state == SceneState.LOCK && worldSpec() == null")
        assertTrue("锁屏无样式世界必须交回", gate >= 0)
        val gateBlock = body.substring(gate).substringBefore("return")
        assertTrue("交回分支必须清世界层", gateBlock.contains("bindWorld(null"))
        assertTrue("交回分支必须还原系统时钟", gateBlock.contains("handBackSystemContent(layer)"))
        assertTrue("交回分支必须撤内容层", gateBlock.contains("releaseContentLayers(layer)"))
        val clockAt = body.indexOf("applyStaticClock(layer, state)")
        assertTrue("交回必须发生在自绘钟落位之前", clockAt > gate)
    }

    @Test
    fun guardReleasesSameFrameSelfClockGone() {
        val at = hook.indexOf("private fun installLockClockGuard")
        assertTrue("找不到锁屏钟压制守卫", at >= 0)
        val body = hook.substring(at).substringBefore("private fun removeLockClockGuard")
        val gate = body.indexOf("layer.selfClockBound")
        assertTrue("守卫必须按自绘钟在场判断", gate >= 0)
        val hideAt = body.indexOf("hideLockClock(clock)")
        assertTrue("放行判断必须在压钟之前", hideAt > gate)
    }

    @Test
    fun everyTeardownBranchHandsBack() {
        for (anchor in listOf(
            "stage-pump-gate",
            "stage-surface-off",
            "stage-secure",
            "stage-nobridge",
        )) {
            val at = hook.indexOf(anchor)
            assertTrue("找不到撤层分支 $anchor", at >= 0)
            val branch = hook.substring(at).substringBefore("return false")
            assertTrue("$anchor 撤层必须交回系统时钟", branch.contains("handBackSystemContent(layer)"))
        }
        val hiddenAt = hook.indexOf("stage-aod-hidden")
        assertTrue("找不到息屏根撤层分支", hiddenAt >= 0)
        val hiddenBranch = hook.substring(hiddenAt).substringBefore("stopChoreographer(layer)")
        assertTrue("息屏根撤层必须交回系统时钟", hiddenBranch.contains("handBackSystemContent(layer)"))
    }
}
