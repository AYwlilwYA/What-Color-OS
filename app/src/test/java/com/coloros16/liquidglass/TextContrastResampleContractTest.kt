package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 文字取色的常驻开销契约：onDraw 只做变更检测（位置 / 亮度网格代数），
 * 无变化不重算；诊断日志的字符串拼接必须发生在门控之后。
 */
class TextContrastResampleContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText()

    private fun policy(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/text/TextColorPolicy.kt",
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

    @Test
    fun resampleSkipsWhenGridAndPositionUnchanged() {
        val b = body(hook(), "maybeResampleTextContrast")
        assertTrue("maybeResampleTextContrast 未找到", b.isNotEmpty())
        assertTrue("缺少亮度网格代际比对", b.contains("entry.snapshotId == brightnessGridGen"))
        assertTrue("缺少位置容差比对", b.contains("abs(entry.x - loc[0]) <= 1"))
        assertTrue("缺少位置容差比对", b.contains("abs(entry.y - loc[1]) <= 1"))
    }

    @Test
    fun skipHappensBeforeResolvingColor() {
        val b = body(hook(), "maybeResampleTextContrast")
        val skip = b.indexOf("entry.snapshotId == brightnessGridGen")
        val resolve = b.indexOf("resolveReadableTextColor(")
        assertTrue("skip=$skip resolve=$resolve", skip in 0 until resolve)
    }

    @Test
    fun brightnessGridBumpsGeneration() {
        val b = body(hook(), "updateQsBrightnessLocked")
        assertTrue("updateQsBrightnessLocked 未找到", b.isNotEmpty())
        assertTrue("网格重建后未递增代际", b.contains("brightnessGridGen++"))
    }

    @Test
    fun textColorDiagnosticsBuildStringOnlyWhenEnabled() {
        val lines = policy().lines().filter { it.contains("EngineLog.log(\"TextColor\"") }
        assertTrue("未找到 TextColor 诊断行（正则/写法变更后本契约失效）", lines.isNotEmpty())
        val unguarded = lines.filterNot { it.contains("fullLogEnabled()") }
        assertEquals("存在未门控的诊断行（门控关闭时仍会拼字符串）：$unguarded", 0, unguarded.size)
    }

    @Test
    fun periodicSweepUsesEventTruthNotStaleHeight() {
        val src = hook()
        val at = src.indexOf("textForceRefreshRunnable")
        assertTrue("textForceRefreshRunnable 未找到", at > 0)
        val window = src.substring(at, minOf(at + 2400, src.length))
        assertTrue("周期重扫未用展开事件真值", window.contains("isShadeActiveNow()"))
        assertTrue(
            "周期重扫仍在用可能卡 true 的展开高度判据",
            !window.contains("panelExpansionActive || isHeadsUpHostActive()"),
        )
    }

    /** 按 `object Name` 声明定位块（内部的 intercept 是方法，不能按 `fun` 找）。 */
    private fun objectBody(text: String, name: String): String {
        val at = text.indexOf("object $name")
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

    @Test
    fun systemWideLightTextQueryIsNotHijackedByForceWhite() {
        val b = objectBody(hook(), "EffectQsNeedLight")
        assertTrue("EffectQsNeedLight 未找到", b.isNotEmpty())
        assertTrue("有实测亮度时应按亮度回答", b.contains("wantDarkText("))
        assertTrue(
            "已答过就必须沿用上次答复（交还系统会把文字写回黑色）",
            b.contains("lastQsNeedLightAnswer"),
        )
        assertTrue(
            "系统级「文字要不要浅色」不得由「玻璃区域强制白」局部开关决定",
            !b.contains("textForceWhiteEnabled"),
        )
        assertTrue(
            "无亮度数据时默认白字（用户口径：默认白，不对再变）",
            Regex("if \\(brightness < 0\\) \\{[^}]*return true").containsMatchIn(b),
        )
        assertTrue("无可见亮度时必须交还系统", b.contains("visibleBrightnessAvailable()"))
        assertTrue("可见图未就绪时先按渲染快照作答", b.contains("colorDataTrusted() && qsPanelBrightness >= 0 -> qsPanelBrightness"))
    }

    @Test
    fun panelMotionKeepsCurrentTextColor() {
        val h = hook()
        val ready = body(h, "colorDecisionReady")
        assertTrue("colorDecisionReady 未找到", ready.isNotEmpty())
        assertTrue("面板运动期判色门控必须保留", ready.contains("motionBlocksColor()"))
        assertTrue(
            "运动门控只在有本场景可见抓图时生效（否则首帧只能留系统黑字）",
            h.contains("fun motionBlocksColor(): Boolean = isMotionActive && visibleFresh"),
        )
        assertTrue(
            "textDecisionSettled 缺失或未取反运动态",
            h.contains("fun textDecisionSettled(): Boolean = !isMotionActive"),
        )
        val setColor = body(h, "applyLocalTextContrast")
        assertTrue("setTextColor 路径运动期必须直接放行", setColor.contains("if (motionBlocksColor()) return chain.proceed()"))
        val onDraw = body(h, "maybeResampleTextContrast")
        assertTrue("onDraw 路径运动期必须跳过", onDraw.contains("if (motionBlocksColor()) return"))
    }

    @Test
    fun unknownBrightnessDefaultsToWhiteText() {
        val inj = body(policy(), "systemQsColorInjected")
        assertTrue("systemQsColorInjected 未找到", inj.isNotEmpty())
        assertTrue("面板无数据默认白字", Regex("if \\(panelActive\\) \\{[^}]*return aPrefix or 0xFFFFFF").containsMatchIn(inj))
        assertTrue("系统通道未知时默认白字", inj.contains("else -> aPrefix or 0xFFFFFF"))
        assertTrue("不得再回落到系统原色", !inj.contains("else -> original"))
    }

    @Test
    fun activePanelUsesVisibleSourceOnly() {
        val p = policy()
        val bg = body(p, "backgroundBrightnessFor")
        assertTrue("backgroundBrightnessFor 未找到", bg.isNotEmpty())
        assertTrue("面板文字判据必须由调用方传入", bg.contains("panelText: Boolean"))
        assertTrue("面板文字优先可见矩形", bg.contains("val v = BlurDrawHook.visibleBrightnessInRect("))
        assertTrue("可见矩形有值就必须采用", bg.contains("if (v >= 0) return v"))
        assertTrue(
            "只有可见图未就绪才回退面板底下内容（否则首帧整片黑字）",
            bg.indexOf("if (v >= 0) return v") in 0 until bg.indexOf("screenBrightnessInRect("),
        )
        val inj = body(p, "systemQsColorInjected")
        assertTrue("面板活跃且无数据时默认白字", Regex("if \\(panelActive\\) \\{[^}]*return aPrefix or 0xFFFFFF").containsMatchIn(inj))
        assertTrue("面板活跃时不得再算壁纸快照亮度", inj.contains("panelActive -> -1"))
        assertTrue("面板活跃且无可见数据时必须按需补抓", inj.contains("requestVisibleBrightnessRefresh()"))
    }

    @Test
    fun panelTextIsJudgedByViewTreeNotFlappingBooleans() {
        val p = policy()
        assertTrue(
            "面板文字必须按 shade 窗口结构判定",
            body(p, "resolveReadableTextColor").contains("TextScopeMatcher.isInShadeWindow(textView)"),
        )
        val m = File("src/main/kotlin/com/coloros16/liquidglass/hook/text/TextScopeMatcher.kt").readText()
        val b = body(m, "isInShadeWindow")
        assertTrue("isInShadeWindow 未找到", b.isNotEmpty())
        assertTrue("必须按容器类名判", b.contains("isShadeContainerClass"))
        val names = body(m, "isShadeContainerClass")
        assertTrue("必须覆盖 shade 窗口", names.contains("NotificationShadeWindowView"))
        assertTrue("必须覆盖通知面板容器", names.contains("NotificationPanelView"))
    }

    @Test
    fun panelOpenKeepsRenderSnapshot() {
        val h = hook()
        assertTrue(
            "面板开合边界只作废可见亮度",
            h.contains("if (!panelExpansionActive) invalidateVisibleBrightness()"),
        )
        assertTrue(
            "不得在面板开合边界整份作废亮度（否则首帧无判色数据只能写黑字）",
            !h.contains("if (!panelExpansionActive) invalidateBrightnessState()"),
        )
        val v = body(h, "invalidateVisibleBrightness")
        assertTrue("invalidateVisibleBrightness 未找到", v.isNotEmpty())
        assertTrue("渲染快照必须跨面板开合保留", !v.contains("qsPanelBrightness = -1"))
        assertTrue("可见亮度必须作废", v.contains("visibleLumaMap = null"))
        assertTrue("场景变化需重置翻转守卫", v.contains("resetFlipGuards()"))
    }

    @Test
    fun visibleRefreshIsEventDrivenAndThrottled() {
        val h = hook()
        val b = body(h, "requestVisibleBrightnessRefresh")
        assertTrue("requestVisibleBrightnessRefresh 未找到", b.isNotEmpty())
        assertTrue("必须有节流", b.contains("VISIBLE_REFRESH_MIN_GAP_MS"))
        assertTrue("必须补抓可见快照", b.contains("captureVisiblePanelSnapshot()"))
        assertTrue("用完必须回收", b.contains("visible.bitmap.recycle()"))
    }

    @Test
    fun blackFrameIsRejectedOnRenderSnapshotPath() {
        val b = body(hook(), "updateQsBrightnessLocked")
        assertTrue("渲染快照路径必须拒绝整屏黑帧", b.contains("s.avg <= BLACK_FRAME_AVG"))
        val visible = body(hook(), "updateVisibleBrightness")
        assertTrue("可见路径同样必须拒绝黑帧", visible.contains("s.avg <= BLACK_FRAME_AVG"))
    }

    @Test
    fun guardDoesNotHoldDecisionsFarFromThreshold() {
        val p = policy()
        val b = body(p, "systemQsColorInjected")
        assertTrue("远离阈值必须跳过守卫", b.contains("FLIP_GUARD_MARGIN"))
        assertTrue("远离阈值必须强制定色", b.contains("guard?.force(rawLight)"))
        val g = File("src/main/kotlin/com/coloros16/liquidglass/engine/FlipGuard.kt").readText()
        assertTrue("FlipGuard 必须提供 force", g.contains("fun force(value: Boolean)"))
    }

    @Test
    fun wakeSettlesBeforeJudgingColors() {
        val h = hook()
        val trusted = body(h, "colorDataTrusted")
        assertTrue("缺少亮屏稳定窗", trusted.contains("WAKE_SETTLE_MS"))
        assertTrue("缺少亮屏时刻判据", trusted.contains("screenOnAtMs"))
        assertTrue("亮屏前的实测不得算数", trusted.contains("brightnessMeasuredAtMs < screenOnAtMs"))
        assertTrue("缺少稳定窗常量", h.contains("WAKE_SETTLE_MS = "))
        assertTrue(
            "判色就绪必须建立在数据可信之上",
            body(h, "colorDecisionReady").contains("colorDataTrusted()"),
        )
        val recv = h.substring(h.indexOf("ACTION_SCREEN_OFF"), h.indexOf("ACTION_SCREEN_OFF") + 2200)
        assertTrue("灭屏必须作废亮度", recv.contains("invalidateBrightnessState()"))
        assertTrue("亮屏必须记录亮屏时刻", recv.contains("screenOnAtMs = SystemClock.uptimeMillis()"))
        assertTrue(
            "亮度实测成功必须记时刻",
            body(h, "updateQsBrightnessLocked").contains("brightnessMeasuredAtMs = SystemClock.uptimeMillis()"),
        )
        assertTrue(
            "可见亮度实测成功必须记时刻",
            body(h, "updateVisibleBrightness").contains("brightnessMeasuredAtMs = SystemClock.uptimeMillis()"),
        )
    }

    @Test
    fun brightnessDecisionLogIsRateLimited() {
        val src = policy()
        assertTrue("缺少限频常量", src.contains("BRIGHTNESS_LOG_GAP_MS"))
        val b = body(src, "logBrightnessDecision")
        assertTrue("logBrightnessDecision 未找到", b.isNotEmpty())
        assertTrue("缺少时间限频判据", b.contains("BRIGHTNESS_LOG_GAP_MS"))
    }

    private fun duo(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/statusbar/StatusBarDuoView.kt",
    ).readText()

    @Test
    fun panelHeaderJudgesByVisibleBrightness() {
        val b = body(policy(), "resolveReadableTextColor")
        assertTrue("面板头部规则未找到", b.contains("isQsPanelHeaderText"))
        val header = b.substring(b.indexOf("isQsPanelHeaderText"))
        assertTrue(
            "面板头部必须按压暗后的可见亮度判（否则亮壁纸+重压暗会画深色字）",
            header.contains("panelLevel = true"),
        )
    }

    @Test
    fun elementTextSamplesVisibleRectUnderText() {
        val p = policy()
        val b = body(p, "systemQsColorInjected")
        assertTrue("systemQsColorInjected 未找到", b.isNotEmpty())
        assertTrue("矩形亮度必须优先于其它来源", b.contains("rectBrightness >= 0 -> rectBrightness"))
        assertTrue("无矩形快照时才回退亮度网格", b.contains("BlurDrawHook.localBrightnessAt(screenX, screenY)"))
        val r = body(p, "backgroundBrightnessFor")
        assertTrue("backgroundBrightnessFor 未找到", r.isNotEmpty())
        assertTrue("必须按文字自身矩形取样，不能只取中心点", r.contains("visibleBrightnessInRect("))
        assertTrue("收起态也必须按文字矩形取真实内容", r.contains("screenBrightnessInRect("))
        assertTrue("面板文字按调用方传入的判断选源", r.contains("panelText"))
    }

    @Test
    fun rectBrightnessAveragesRealPixels() {
        val b = body(hook(), "averageLumaInRect")
        assertTrue("averageLumaInRect 未找到", b.isNotEmpty())
        assertTrue("矩形外查询不得拿边缘格冒充", b.contains("BrightnessGrid.covers("))
        assertTrue("需按 1/4 亮度图逐像素平均", b.contains("luma[row + x]"))
        val l = body(hook(), "buildLumaMapLocked")
        assertTrue("buildLumaMapLocked 未找到", l.isNotEmpty())
        assertTrue("亮度图必须逐像素生成", l.contains("BrightnessGrid.luminance("))
        val s = body(hook(), "updateQsBrightnessLocked")
        assertTrue("渲染快照也要发布亮度图", s.contains("screenLumaMap = buildLumaMapLocked("))
        assertTrue("收起态判色数据灭屏必须作废", body(hook(), "invalidateBrightnessState").contains("screenLumaMap = null"))
    }

    @Test
    fun textFlipIsDebouncedAcrossSingleBadFrame() {
        val p = policy()
        val b = body(p, "systemQsColorInjected")
        assertTrue("缺少翻转守卫接入", b.contains("guard?.decide("))
        val g = body(p, "guardFor")
        assertTrue("guardFor 未找到", g.isNotEmpty())
        assertTrue("按控件取守卫实例", g.contains("flipGuards.getOrPut("))
        assertTrue("每个文字控件一份守卫", p.contains("WeakHashMap<TextView, FlipGuard>"))
        assertTrue(
            "面板开合 / 灭屏必须重置守卫（否则新场景要等两次一致才定色）",
            body(hook(), "invalidateBrightnessState").contains("resetFlipGuards()"),
        )
    }

    @Test
    fun offScreenMeasurementsAreRejected() {
        val p = policy()
        assertTrue(
            "灭屏期间不得改文字颜色（黑帧会判成白字）",
            body(p, "resolveReadableTextColor").contains("BlurDrawHook.colorDecisionReady()"),
        )
        val h = hook()
        assertTrue(
            "亮度扫描必须门控交互态",
            body(h, "updateQsBrightnessLocked").contains("screenInteractiveNow()"),
        )
        assertTrue(
            "可见亮度扫描必须门控交互态",
            body(h, "updateVisibleBrightness").contains("screenInteractiveNow()"),
        )
        assertTrue(
            "整屏纯黑帧不得覆盖上次有效亮度",
            body(h, "updateVisibleBrightness").contains("BLACK_FRAME_AVG"),
        )
        assertTrue(
            "灭屏必须作废亮度数据",
            body(h, "invalidateBrightnessState").contains("visibleLumaMap = null"),
        )
        assertTrue(
            "刚亮屏首帧实测未回来前不得判色",
            body(h, "brightnessFresh").contains("screenInteractiveNow()"),
        )
        assertTrue(
            "面板活跃却没有可见亮度时不得用壁纸亮度顶替",
            body(h, "colorDecisionReady").contains("!visibleFresh"),
        )
    }

    @Test
    fun visibleBrightnessComesFromUnfilteredScreenCapture() {
        val src = hook()
        val b = body(src, "captureVisiblePanelSnapshot")
        assertTrue("captureVisiblePanelSnapshot 未找到", b.isNotEmpty())
        assertTrue("可见亮度必须抓含 shade 的整屏（不能排除玻璃）", b.contains("NO_CAPTURE_EXCLUDES"))
        assertTrue("可见亮度抓图需降采样", b.contains("VISIBLE_BRIGHTNESS_SCALE"))
    }

    @Test
    fun visibleBrightnessScanIsWiredIntoTextScan() {
        val b = body(hook(), "runBrightnessScanAsync")
        assertTrue("runBrightnessScanAsync 未找到", b.isNotEmpty())
        assertTrue("未更新可见亮度", b.contains("updateVisibleBrightness("))
        assertTrue("可见亮度只在面板活跃时抓", b.contains("isShadeActiveNow()"))
        assertTrue("可见快照用完必须回收", b.contains("bitmap.recycle()"))
    }

    @Test
    fun localBrightnessRejectsOutOfRegionQueries() {
        val b = body(hook(), "localBrightnessAt")
        assertTrue("localBrightnessAt 未找到", b.isNotEmpty())
        assertTrue(
            "区域快照外的查询不得拿边缘格冒充",
            b.contains("BrightnessGrid.covers("),
        )
    }

    @Test
    fun duoTintUsesVisibleBrightnessAndHysteresis() {
        val b = body(duo(), "correctTintOnDraw")
        assertTrue("correctTintOnDraw 未找到", b.isNotEmpty())
        assertTrue("状态栏图标与面板头部同口径（可见亮度）", b.contains("visibleBrightnessAt("))
        assertTrue("状态栏图标需滞回，避免黑白翻转", b.contains("TextTintHysteresis.wantDarkText("))
    }
}
