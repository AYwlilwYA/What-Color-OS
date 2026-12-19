package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.PanelExpandedTruth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 区域抓屏的面板让路判据与越界回退契约：
 * 展开真值必须走事件态（分离分数 / 权威布尔），抓屏 500ms 窗口只兜底；
 * 区域快照只有完全覆盖元素时才可采样，否则显式回退整屏。
 */
class PanelCaptureGateContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText()

    private fun truth(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/engine/PanelExpandedTruth.kt",
    ).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until text.length) {
            val c = text[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    private fun block(text: String, from: String, to: String): String {
        val a = text.indexOf(from)
        if (a < 0) return ""
        val b = text.indexOf(to, a + from.length)
        return if (b < 0) text.substring(a) else text.substring(a, b)
    }

    private fun expanded(
        sepKnown: Boolean = false,
        sepFraction: Float = 0f,
        panelKnown: Boolean = false,
        panel: Boolean = false,
        qsKnown: Boolean = false,
        qs: Boolean = false,
        preAgs: Boolean = false,
        now: Boolean = false,
    ): Boolean = PanelExpandedTruth.isExpanded(
        sepStateKnown = sepKnown,
        sepPanelFraction = sepFraction,
        panelExpandedKnown = panelKnown,
        panelExpandedAuthoritative = panel,
        qsExpandedKnown = qsKnown,
        qsExpandedAuthoritative = qs,
        preAgsPanelOpen = preAgs,
        fallbackRenderingNow = now,
        eps = 0.01f,
    )

    // ---------------------------------------------------------------- 真值合并

    @Test
    fun separateFractionIsTheOnlyTruthInSeparateMode() {
        assertFalse("分数归零即收起，其他源残留 true 不得续命", expanded(
            sepKnown = true, sepFraction = 0f,
            panelKnown = true, panel = true, qsKnown = true, qs = true,
            preAgs = true, now = true,
        ))
        assertTrue("分数展开即展开", expanded(sepKnown = true, sepFraction = 0.5f, now = false))
        assertFalse("回弹尾帧未达阈值仍算收起", expanded(sepKnown = true, sepFraction = 0.005f, now = true))
        assertTrue("越过阈值即算展开", expanded(sepKnown = true, sepFraction = 0.02f, now = false))
    }

    @Test
    fun aospAuthoritativeBooleanBeatsRenderingWindow() {
        assertTrue("权威态展开，抓屏窗口过期也必须算展开", expanded(
            panelKnown = true, panel = true, now = false,
        ))
        assertFalse("权威态收起，抓屏窗口残留不得续命", expanded(
            panelKnown = true, panel = false, now = true,
        ))
    }

    @Test
    fun qsAuthoritativeUsedWhenPanelStateUnwired() {
        assertTrue(expanded(qsKnown = true, qs = true, now = false))
        assertFalse(expanded(qsKnown = true, qs = false, now = true))
    }

    @Test
    fun preAgsFlagIsLastResortBeforeRenderingWindow() {
        assertTrue(expanded(preAgs = true, now = false))
        assertTrue(expanded(preAgs = false, now = true))
        assertFalse(expanded(preAgs = false, now = false))
    }

    @Test
    fun noTruthWiredFallsBackToRenderingWindow() {
        assertTrue(expanded(now = true))
        assertFalse(expanded(now = false))
    }

    // ---------------------------------------------------------------- 活跃态（可见 / 收起尾）

    private fun active(
        expanded: Boolean = false,
        truthKnown: Boolean = true,
        renderingFresh: Boolean = false,
        lastExpandedAtMs: Long = 0L,
        nowMs: Long = 10_000L,
        tailMs: Long = 500L,
    ): Boolean = PanelExpandedTruth.isActive(
        expanded = expanded,
        truthKnown = truthKnown,
        renderingFresh = renderingFresh,
        lastExpandedAtMs = lastExpandedAtMs,
        nowMs = nowMs,
        tailMs = tailMs,
    )

    @Test
    fun knownTruthClosedIgnoresFreshCapture() {
        assertFalse(
            "真值已接线且收起：抓屏新鲜度不得续命（C15 收起态 sfc 恒 valid 会自反馈）",
            active(expanded = false, truthKnown = true, renderingFresh = true),
        )
    }

    @Test
    fun knownTruthExpandedIsActive() {
        assertTrue(active(expanded = true, truthKnown = true, renderingFresh = false))
    }

    @Test
    fun collapseTailIsBoundedByLastExpanded() {
        assertTrue("收起尾内仍算活跃", active(lastExpandedAtMs = 9_700L, nowMs = 10_000L, tailMs = 500L))
        assertFalse("收起尾过期即不活跃", active(lastExpandedAtMs = 9_000L, nowMs = 10_000L, tailMs = 500L))
        assertFalse(
            "抓屏新鲜度不能延长收起尾",
            active(lastExpandedAtMs = 9_000L, nowMs = 10_000L, tailMs = 500L, renderingFresh = true),
        )
    }

    @Test
    fun unwiredTruthFallsBackToRendering() {
        assertTrue(active(truthKnown = false, renderingFresh = true))
        assertFalse(active(truthKnown = false, renderingFresh = false))
    }

    @Test
    fun hookGatesActiveOnTruthAndTail() {
        val src = hook()
        val body = body(src, "isShadeActiveNow")
        assertTrue("走共用引擎", body.contains("PanelExpandedTruth.isActive("))
        assertTrue("真值接线判定", body.contains("shadeExpansionTruthKnown()"))
        assertTrue("抓屏新鲜度只作兜底入参", body.contains("renderingFresh = shadeRenderingEvidence()"))
        assertTrue("收尾窗只由真值推进", body.contains("lastShadeExpandedAtMs = now"))
        assertFalse("不得无条件并入抓屏窗口", body.contains("isShadeExpandedNow() || isShadeRenderingNow()"))
        val knownAt = src.indexOf("private fun shadeExpansionTruthKnown()")
        assertTrue("真值接线判定函数存在", knownAt >= 0)
        val known = src.substring(knownAt, (knownAt + 400).coerceAtMost(src.length))
        assertTrue(known.contains("sepStateKnown"))
        assertTrue(known.contains("panelExpandedKnown"))
        assertTrue(known.contains("qsExpandedKnown"))
        val evidenceAt = src.indexOf("private fun shadeRenderingEvidence()")
        assertTrue("抓屏证据函数存在", evidenceAt >= 0)
        val evidence = src.substring(evidenceAt, (evidenceAt + 300).coerceAtMost(src.length))
        assertTrue("PRE_AGSL 不得用抓屏新鲜度当证据", evidence.contains("posteffectArchProbed != PosteffectArch.PRE_AGSL"))
        assertTrue(evidence.contains("isShadeRenderingNow()"))
    }

    /** 阳性对照：旧判据只看 500ms 抓屏窗口，间隔一大就把展开误判成收起。 */
    @Test
    fun positiveControlOldWindowAloneMissedLongIntervalExpanded() {
        val renderingNow = false
        val old = renderingNow
        val now = expanded(panelKnown = true, panel = true, now = renderingNow)
        assertFalse("旧判据在长间隔下误判收起", old)
        assertTrue("事件真值修正后仍判展开", now)
    }

    @Test
    fun engineDeclaresHeightIsNotATruthSource() {
        assertFalse("引擎不得接收展开高度", truth().contains("panelExpansion"))
        assertTrue("收口口径写在引擎里", truth().contains("setExpansionHeight"))
    }

    // ---------------------------------------------------------------- hook 接线

    @Test
    fun hookRoutesExpansionThroughSharedEngine() {
        val gate = block(hook(), "private fun isShadeExpandedNow()", "private fun isShadeActiveNow()")
        assertTrue("走共用真值合并", gate.contains("PanelExpandedTruth.isExpanded("))
        assertTrue("分离分数接线", gate.contains("sepPanelFraction = sepPanelFraction"))
        assertTrue("权威布尔接线", gate.contains("panelExpandedAuthoritative = panelExpandedAuthoritative"))
        assertTrue("抓屏窗口只作兜底入参", gate.contains("fallbackRenderingNow = shadeRenderingEvidence()"))
        assertTrue("阈值与分离开合共用", gate.contains("eps = SEP_PANEL_OPEN_EPS"))
        assertFalse("不得拿展开高度当判据", gate.contains("panelExpansionPx"))
        assertFalse("不得拿展开中标志当判据", gate.contains("panelExpansionActive"))
    }

    @Test
    fun regionSelectorYieldsToEventTruth() {
        val src = body(hook(), "regionRenderSourceSnapshot")
        assertTrue("面板可见期不用区域快照", src.contains("if (isShadeActiveNow()) return null"))
        assertFalse("不能只看抓屏窗口", src.contains("if (isShadeRenderingNow()) return null"))
    }

    @Test
    fun periodicCaptureUsesEventTruthOnBothBranches() {
        val src = hook()
        assertTrue(
            "瞬态强制抓与兜底抓都走事件真值",
            Regex("""if \(!isShadeActiveNow\(\) \|\| preAgsShadeCapture\) \{""").findAll(src).count() >= 2,
        )
        assertFalse("旧窗口判据不得留在抓屏分支", src.contains("if (!isShadeRenderingNow() || preAgsShadeCapture)"))
    }

    // ---------------------------------------------------------------- 越界回退

    @Test
    fun regionSnapshotRequiresFullContainment() {
        val src = body(hook(), "regionRenderSourceSnapshot")
        assertTrue("有覆盖容差常量", src.contains("REGION_CONTAIN_EPS"))
        assertTrue("四边都要包住", src.contains("screenRegion.left >= rs.region.left - REGION_CONTAIN_EPS"))
        assertTrue(src.contains("screenRegion.top >= rs.region.top - REGION_CONTAIN_EPS"))
        assertTrue(src.contains("screenRegion.right <= rs.region.right + REGION_CONTAIN_EPS"))
        assertTrue(src.contains("screenRegion.bottom <= rs.region.bottom + REGION_CONTAIN_EPS"))
        assertFalse("相交判据会放行部分覆盖", src.contains("RectF(rs.region).intersect(screenRegion)"))
    }

    @Test
    fun rejectBoundsLogsAndFallsBackToFullScreen() {
        val src = body(hook(), "regionRenderSourceSnapshot")
        assertTrue("覆盖不足必须打日志", src.contains("region-reject-bounds"))
        assertTrue("覆盖不足必须拒绝区域快照", src.contains("return null"))
        val resolve = body(hook(), "resolveRenderSource")
        assertTrue(
            "拒绝后走整屏快照请求",
            resolve.contains("val regionSnap = if (wallpaper == null) regionRenderSourceSnapshot(id, screenRegion) else null") &&
                resolve.contains("val snap = wallpaper ?: regionSnap ?: requestScreenSnapshotAsync()"),
        )
    }

    // ---------------------------------------------------------------- 岛窗自采样

    @Test
    fun islandWindowIsExcludedFromCapture() {
        val excludes = body(hook(), "collectExcludes")
        assertTrue("岛窗进排除集", excludes.contains("ExcludeSpec(id = \"island\""))
        assertTrue("解析岛窗 sfc", excludes.contains("resolveIslandSfc()"))
        assertTrue("排除集带诊断", excludes.contains("island=\${exclName(island"))
    }

    @Test
    fun islandSfcResolvedFromItsOwnWindowRoot() {
        val src = body(hook(), "resolveIslandSfc")
        assertTrue("取岛窗根", src.contains("SeedlingIslandWindow.islandRootView()"))
        assertTrue("换根即清缓存", src.contains("root !== islandSfcRoot"))
        assertTrue("未 attach 不解析", src.contains("root.isAttachedToWindow"))
        assertTrue("方法反射通道", src.contains("reflectViewRootSurfaceControl(root)"))
        assertTrue("字段兜底通道", src.contains("fieldViewRootSurfaceControl(vri)"))
    }

    @Test
    fun ownWindowIdentityRecognizesIsland() {
        assertTrue(
            "身份判据认岛窗根",
            body(hook(), "isGlassOwnWindowRoot")
                .contains("SeedlingIslandWindow.islandRootView() === rootView"),
        )
        assertTrue(
            "岛窗暴露根 View",
            File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt")
                .readText().contains("internal fun islandRootView(): View?"),
        )
    }

    @Test
    fun bothCapturePathsShareOneExcludeList() {
        val src = body(hook(), "captureElementBackground")
        assertTrue(
            "区域与整屏共用同一排除集",
            Regex("""collectExcludes\(shade\)""").findAll(src).count() >= 2,
        )
    }

    // ---------------------------------------------------------------- 源类型硬判据

    @Test
    fun sourceKindIsTheHardCriterionNotElementSource() {
        val src = body(hook(), "resolveRenderSource")
        assertTrue(
            "区域命中与整屏回退分开取",
            src.contains("val regionSnap = if (wallpaper == null) regionRenderSourceSnapshot(id, screenRegion) else null"),
        )
        assertTrue(
            "来源由区域命中判定",
            src.contains("wallpaper != null -> \"shade-wallpaper\"") &&
                src.contains("regionSnap != null -> \"region\"") &&
                src.contains("else -> \"full\""),
        )
        assertTrue("三条出口都带真实来源", Regex("""sourceKind = sourceKind""").findAll(src).count() >= 3)
        assertTrue("来源翻转有独立日志", hook().contains("resolve: srcKind="))
        assertTrue("coord 行输出来源", hook().contains("srcKind=\${renderSource.sourceKind}"))
        assertTrue(
            "coord 判重键含来源",
            block(hook(), "val coordKey =", "if (lastCoordRenderKey")
                .contains("kind=\${renderSource.sourceKind}"),
        )
    }

    /** 阳性对照：`isElementSource` 全仓只有 true，拿它判区域源 = 拿恒真值当判据。 */
    @Test
    fun positiveControlElementSourceIsConstant() {
        val values = Regex("""isElementSource\s*=\s*(true|false)""")
            .findAll(hook()).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("true"), values)
    }
}
