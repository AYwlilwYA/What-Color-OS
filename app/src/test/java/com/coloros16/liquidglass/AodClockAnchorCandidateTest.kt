package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodStageAnchors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏时钟锚点候选：id 优先、类名兜底的契约。
 *
 * 时钟内容可能由插件提供（类名不在本进程类空间），故必须有 id 路径。
 */
class AodClockAnchorCandidateTest {

    private val roms = listOf(
        "reference/pdem30/decompiled/systemui/sources",
        "reference/dc_sysui_160014/sources",
    )

    private fun root(): File {
        var dir = File(System.getProperty("user.dir"))
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").exists()) {
            dir = dir.parentFile
        }
        return dir
    }

    @Test
    fun candidateIdsResolveInBothRomsByName() {
        val base = root()
        for (name in AodStageAnchors.AOD_CLOCK_IDS) {
            for (r in roms) {
                val rf = File(base, "$r/com/android/systemui/R.java")
                assertTrue("$r R.java", rf.isFile)
                val hit = rf.useLines { lines ->
                    lines.any { it.contains("public static final int $name = 0x") }
                }
                assertTrue("$r id.$name", hit)
            }
        }
    }

    @Test
    fun candidateIdValuesDifferAcrossRomsSoNameLookupIsRequired() {
        val base = root()
        for (name in AodStageAnchors.AOD_CLOCK_IDS) {
            val values = roms.map { r ->
                val rf = File(base, "$r/com/android/systemui/R.java")
                rf.useLines { lines ->
                    lines.first { it.contains("public static final int $name = 0x") }
                        .substringAfter("= ").trim().removeSuffix(";")
                }
            }
            assertTrue("$name 两代 id 数值应不同，故必须按名解析", values[0] != values[1])
        }
    }

    @Test
    fun anchorPickIsStableAndMissDiagResolvesByName() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        val fn = hook.substringAfter("private fun findAodClock(").substringBefore("private var lazyMountEdge")
        assertTrue("尺寸为 0 的候选也要记下来（否则 apply 与 restore 可能拿到不同层级的视图）", fn.contains("zeroSized"))
        assertTrue(
            "放宽返回必须排在类名兜底之前（类名兜底可能返回更外层宿主，锚点层级会漂）",
            fn.indexOf("if (zeroSized != null)") in 0 until fn.indexOf("findByClassSuffix"),
        )
        assertTrue(
            "已布局的共用宿主必须优先于零尺寸候选（零尺寸视图上写不进任何属性）",
            fn.indexOf("noteClockSource(\"shared:") in 0 until fn.indexOf("if (zeroSized != null)"),
        )
        val diag = hook.substringAfter("private fun clockMissDiag(").substringBefore("private class ClockTreeScan")
        assertTrue("miss 诊断必须按名解析 id", diag.contains("val rid = id(name)"))
        assertFalse("诊断不许只读缓存（未解析的候选会被漏报成空）", diag.contains("ids[name] ?: 0"))
    }

    @Test
    fun fullScreenClockHostGetsAlphaOnly() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/ClockAnchorApply.kt").readText()
        assertTrue(
            "整屏容器一律走引擎策略件判定（比例只留一份真值）",
            src.contains("val container = AodClockTargetPolicy.isFullScreen(w, h, screenW, screenH)"),
        )
        val body = src.substringAfter("if (container) {").substringBefore("} else if (rest != null)")
        assertTrue("容器分支不许平移", body.contains("dx = 0f") && body.contains("dy = 0f"))
        assertTrue("容器分支不许旋转", src.contains("val rot = if (container) 0f else anchor.rotationDeg"))
        assertTrue("容器分支仍要落透明度", src.contains("apply-container"))
        assertTrue(
            "容器分支的缩放/拉伸必须归一",
            src.contains("val scale = if (container) {") &&
                src.contains("val sx = if (container) 1f") &&
                src.contains("val sy = if (container) 1f"),
        )
    }

    @Test
    fun candidateIdsAreFiveAndAllNonEmpty() {
        assertEquals(5, AodStageAnchors.AOD_CLOCK_IDS.size)
        for (n in AodStageAnchors.AOD_CLOCK_IDS) assertTrue("id 名不得为空: $n", n.isNotBlank())
    }

    @Test
    fun candidateIdsHaveNoDuplicates() {
        assertEquals(
            AodStageAnchors.AOD_CLOCK_IDS.size,
            AodStageAnchors.AOD_CLOCK_IDS.toSet().size,
        )
    }

    @Test
    fun innermostClockComesFirstOuterContainerLast() {
        val ids = AodStageAnchors.AOD_CLOCK_IDS
        assertEquals("最内层时钟容器优先", AodStageAnchors.ID_AOD_CLOCK_LAYOUT, ids[0])
        assertEquals("最外层根容器兜底", AodStageAnchors.ID_AOD_CLOCK_ROOT, ids[ids.size - 1])
    }

    @Test
    fun concreteClockViewsPrecedeThemeContainer() {
        val ids = AodStageAnchors.AOD_CLOCK_IDS.toList()
        val defaultIdx = ids.indexOf(AodStageAnchors.ID_AOD_DEFAULT_CLOCK)
        val analogIdx = ids.indexOf(AodStageAnchors.ID_AOD_ANALOG_CLOCK)
        val themeIdx = ids.indexOf(AodStageAnchors.ID_AOD_THEME_LAYOUT)
        assertTrue(defaultIdx in 0 until themeIdx)
        assertTrue(analogIdx in 0 until themeIdx)
    }

    @Test
    fun candidateIdsMatchDecompiledNames() {
        assertEquals("clock_layout", AodStageAnchors.ID_AOD_CLOCK_LAYOUT)
        assertEquals("aod_default_clock_view", AodStageAnchors.ID_AOD_DEFAULT_CLOCK)
        assertEquals("aod_analog_clock_view", AodStageAnchors.ID_AOD_ANALOG_CLOCK)
        assertEquals("aod_global_theme_layout", AodStageAnchors.ID_AOD_THEME_LAYOUT)
        assertEquals("clock_root_view", AodStageAnchors.ID_AOD_CLOCK_ROOT)
    }

    @Test
    fun innerClockSuffixMatchesDecompiledClass() {
        assertEquals(".ClockLayout", AodStageAnchors.SUFFIX_AOD_CLOCK_INNER)
        assertTrue(
            "内层后缀应命中反编译实证的时钟容器类名",
            "com.oplus.systemui.aod.aodclock.off.clock.ClockLayout".endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK_INNER),
        )
    }

    @Test
    fun hostContainerSuffixStillMatches() {
        assertTrue(
            "com.oplus.systemui.aod.aodclock.off.AodClockLayout".endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK),
        )
    }

    @Test
    fun innerSuffixDoesNotMatchHostContainer() {
        assertFalse(
            "宿主容器类名不该被内层后缀命中，否则优先级失效",
            "com.oplus.systemui.aod.aodclock.off.AodClockLayout".endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK_INNER),
        )
    }

    @Test
    fun hostSuffixDoesNotMatchInnerClock() {
        assertFalse(
            "com.oplus.systemui.aod.aodclock.off.clock.ClockLayout".endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK),
        )
    }

    @Test
    fun pluginProvidedClassNamesMatchNeitherSuffix() {
        val pluginNames = arrayOf(
            "com.oplus.aod.clock.SomePluginClockView",
            "a.b.c",
            "com.oplusos.aodplugin.view.ClockContainer",
        )
        for (n in pluginNames) {
            assertFalse("插件类名 $n 不该被宿主后缀命中", n.endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK))
            assertFalse("插件类名 $n 不该被内层后缀命中", n.endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK_INNER))
        }
    }

    @Test
    fun positiveControlClassOnlyStrategyMissesPluginClock() {
        val pluginClock = "com.oplus.aod.plugin.RealClockView"
        val byClass = pluginClock.endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK) ||
            pluginClock.endsWith(AodStageAnchors.SUFFIX_AOD_CLOCK_INNER)
        assertFalse("★纯类名策略对插件时钟必 miss —— 这就是真机 stage-static-noclock 的根因", byClass)
        assertTrue("但 id 路径与类名无关，故 id 优先能救", AodStageAnchors.AOD_CLOCK_IDS.isNotEmpty())
    }

    @Test
    fun anchorIdsDoNotCollideWithStageIds() {
        for (n in AodStageAnchors.AOD_CLOCK_IDS) {
            assertFalse("时钟候选 id 不该与舞台 id 重名: $n", AodStageAnchors.IDS.contains(n))
        }
    }

    @Test
    fun allStageIdsStillSix() {
        assertEquals("舞台 id 表不受本次新增影响", 6, AodStageAnchors.IDS.size)
    }

    @Test
    fun secureSuffixesUnaffected() {
        assertEquals(5, AodStageAnchors.SECURE_SUFFIXES.size)
    }

    @Test
    fun restoreFallsBackToTheViewThatWasApplied() {
        val hook = File(root(), "app/src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue(
            "息屏时钟候选按当下可见性挑，收尾时共用宿主可能已隐藏 ⇒ 必须记下施加时那个视图",
            hook.contains("private fun noteAodClockApplied"),
        )
        val restore = hook.substringAfter("private fun restoreClocks(").substringBefore("private fun findLockRoot(")
        assertTrue("还原必须走施加时记账的目标", restore.contains("aodClockTarget(stage)"))
        assertFalse("还原不许再按当下树重挑（会挑到别的层，变换留在原视图上）", restore.contains("findAodClock(stage)"))
        val target = hook.substringAfter("private fun aodClockTarget(").substringBefore("private fun findLockClock(")
        assertTrue("没有记账才回退重新挑", target.contains("findAodClock(stage)"))
        assertTrue("还原目标不可见时要留一条可裁决诊断", target.contains("stage-clock-bound"))
        val static = hook.substringAfter("private fun applyStaticClock(").substringBefore("private val driftRuns")
        assertTrue("静止态施加后要记账", static.contains("noteAodClockApplied("))
        val frame = hook.substringAfter("private fun applyClockAnchor(").substringBefore("private fun clockHostOf(")
        assertTrue("转场帧施加后要记账", frame.contains("noteAodClockApplied("))
        val tail = hook.substringAfter("private fun applyClockTailScale(").substringBefore("/** 息屏防烧屏")
        assertTrue("补尾缩放施加后要记账", tail.contains("noteAodClockApplied("))
    }
}
