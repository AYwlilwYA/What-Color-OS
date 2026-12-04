package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodClockTargetPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏时钟落位目标的契约。
 *
 * 真机结论：息屏面命中的共用时钟宿主是整屏容器，它的子树由系统自己摆位（系统改子树
 * translationY 把时钟放到息屏位置）。我们只落透明度；任何「下钻到子树再写平移」的做法
 * 都会覆盖系统定位，把时钟拉回布局原点（实测时钟跑到屏幕顶部）。
 */
class AodClockTargetPolicyTest {

    private fun hook(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()

    @Test
    fun fullScreenRequiresBothAxes() {
        assertTrue(AodClockTargetPolicy.isFullScreen(1080, 2376, 1080, 2376))
        assertTrue("刚好 0.9 也算整屏", AodClockTargetPolicy.isFullScreen(972, 2139, 1080, 2376))
        assertFalse("全宽但矮的时钟块不是整屏", AodClockTargetPolicy.isFullScreen(1080, 212, 1080, 2376))
        assertFalse("全高但窄的不是整屏", AodClockTargetPolicy.isFullScreen(300, 2376, 1080, 2376))
        assertFalse("屏幕未知时一律不判整屏", AodClockTargetPolicy.isFullScreen(1080, 2376, 0, 0))
    }

    /** 息屏面不得接管时钟位置：系统自己摆位，我们只落透明度。 */
    @Test
    fun aodClockPositionStaysWithSystem() {
        val s = hook()
        val fn = s.substringAfter("private fun findAodClock(").substringBefore("private fun findLockClock(")
        assertTrue("息屏面仍取共用宿主", fn.contains("noteClockSource(\"shared:"))
        assertFalse("不得下钻到宿主子树（会覆盖系统定位）", fn.contains("digClockContent"))
        assertFalse("不得按息屏根直接子级取（那是顶部内容层，不是时钟）", fn.contains("findAodContentBlock"))
        assertFalse("不得出现按内容块记账的来源", fn.contains("shared-dig:"))
    }

    /** 整屏判定只允许一份真值：hook 侧不得再写死比例。 */
    @Test
    fun fullScreenRuleHasSingleSource() {
        val apply = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/ClockAnchorApply.kt").readText()
        assertTrue(
            "整屏判定必须走引擎策略件",
            apply.contains("AodClockTargetPolicy.isFullScreen(w, h, screenW, screenH)"),
        )
        assertFalse("不得再写死 0.9 比例", apply.contains("screenW * 0.9f"))
        val body = apply.substringAfter("if (container) {").substringBefore("} else if (rest != null)")
        assertTrue("容器分支不许平移", body.contains("dx = 0f") && body.contains("dy = 0f"))
        assertTrue("容器分支仍要落透明度", apply.contains("apply-container"))
    }

    /** 策略件必须纯 JVM。 */
    @Test
    fun policyIsPureJvm() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/engine/AodClockTargetPolicy.kt").readText()
        assertFalse(src.contains("android."))
    }
}
