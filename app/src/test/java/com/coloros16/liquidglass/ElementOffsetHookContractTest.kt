package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 元素偏移 hook 侧接线：静止落位与边内求值必须同口径消费，否则落位那帧会跳回基值。
 *
 * 修前实测：边内 `stage-clock-curve cx=0.584`，静止 `self-clock cx=540`（基值），
 * 进息屏过渡完成瞬间时钟横跳 90px。
 */
class ElementOffsetHookContractTest {

    private fun src(relative: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$relative").readText().replace("\r\n", "\n")

    /** 表达式体函数（`= ... { }`）的 `body` 只截到 lambda，签名右侧同属函数，需按区段取。 */
    private fun region(text: String, fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        val next = Regex("""\n\s{0,4}(private |internal |override )?fun \w+""")
            .find(text, start + 1)?.range?.first ?: text.length
        return text.substring(start, next)
    }

    private fun body(text: String, fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(from, i + 1)
                }
            }
            i++
        }
        error("$fn 括号不闭合")
    }

    /** 静止落位必须叠加元素偏移：只加漂移不加偏移会让落位帧跳回基值。 */
    @Test
    fun staticClockConsumesElementOffset() {
        val fn = body(src("hook/aod/AodStageHook.kt"), "applyStaticClock")
        assertTrue("静止态读偏移", fn.contains("clockElementOffset(surface)"))
        assertTrue("横向叠加", fn.contains("machineAnchor.centerX + staticOffset.dx"))
        assertTrue("纵向叠加", fn.contains("machineAnchor.centerY + staticOffset.dy"))
    }

    /** 边内求值同样消费，且先叠偏移再叠漂移（顺序决定端点是否连续）。 */
    @Test
    fun edgeClockConsumesElementOffsetBeforeDrift() {
        val fn = body(src("hook/aod/AodStageHook.kt"), "evaluateClockAnchor")
        val off = fn.indexOf("clockElementOffsetAt(edge, t, surface)")
        val drift = fn.indexOf("withDrift(")
        assertTrue("边内读偏移", off >= 0)
        assertTrue("先叠偏移后叠漂移", off in 0 until drift)
    }

    /** 边内偏移必须按时间轴插值，端点与静止帧逐值相等（预览同源）。 */
    @Test
    fun edgeClockOffsetInterpolatesAcrossEdge() {
        val fn = region(src("hook/aod/AodStageHook.kt"), "clockElementOffsetAt")
        assertTrue("走共用时间轴", fn.contains("ElementOffsetTimeline.along"))
        assertTrue("息屏端取息屏键", fn.contains("clockElementOffset(EditSurface.AOD)"))
        assertTrue("锁屏端取锁屏键", fn.contains("clockElementOffset(EditSurface.LOCK)"))
        assertTrue("桌面端归零", fn.contains("SceneState.HOME -> ElementOffset.ZERO"))
        assertFalse("不得只按当前面直读", fn.contains("return clockElementOffset(surface)"))
    }

    /** 偏移读取按面分键：息屏与锁屏互不串。 */
    @Test
    fun offsetReadIsSurfaceScoped() {
        val fn = body(src("hook/aod/AodStageHook.kt"), "clockElementOffset")
        assertTrue("按面取键", fn.contains("if (surface == EditSurface.AOD)"))
        assertTrue("走注册表键名", fn.contains("ElementOffsetStore.read"))
        assertTrue("读失败留诊断", fn.contains("stage-clock-offset-read"))
        assertFalse("不得硬编码键名", fn.contains("\"aod.aod."))
    }

    /** 启航镜片偏移接在圆心，与时钟一样在漂移之前。 */
    @Test
    fun lensConsumesOffsetBeforeDrift() {
        val world = src("hook/aod/AodWorldLayer.kt")
        val fn = body(world, "drawLens")
        val off = fn.indexOf("lensElementOffsetAt(edge, t)")
        val drift = fn.indexOf("AodDrift.offsetY(")
        assertTrue("镜片读偏移", off >= 0)
        assertTrue("先叠偏移后叠漂移", off in 0 until drift)
        val reader = region(world, "lensElementOffset")
        assertTrue("镜片键取注册表", reader.contains("ElementLayout.LENS"))
        val generic = body(world, "aodElementOffset")
        assertTrue("按当前样式取键", generic.contains("KEY_ALIVE_AOD_STYLE_ID"))
        assertTrue("按面取息屏键", generic.contains("EditSurface.AOD"))
    }

    /** 手绘笔迹偏移：息屏端取编辑器值、边末归零，且先叠偏移再叠漂移。 */
    @Test
    fun paintConsumesOffsetBeforeDrift() {
        val world = src("hook/aod/AodWorldLayer.kt")
        val fn = body(world, "drawHandPaint")
        assertTrue("笔迹读偏移", fn.contains("offset = paintElementOffsetAt(edge, t)"))
        val present = body(world, "presentHandPaint")
        assertTrue("纵向按屏高归一", present.contains("HandPaintSource.CENTER_Y + drift + offset.dy"))
        assertTrue("横向按屏宽归一", present.contains("0.5f + offset.dx"))
        assertTrue("贴图落位留诊断", present.contains("world-handpaint-rect"))
        val at = region(world, "paintElementOffsetAt")
        assertTrue("走共用时间轴", at.contains("ElementOffsetTimeline.along"))
        assertTrue("息屏端取编辑器值", at.contains("aodElementOffset(ElementLayout.PAINT)"))
        assertTrue("其余态归零", at.contains("ElementOffset.ZERO"))
    }

    /** 照片网格偏移：只平移内容窗口中心，与时钟/镜片同口径按时间轴过渡。 */
    @Test
    fun photoConsumesOffsetAsWindowCenterShift() {
        val world = src("hook/aod/AodWorldLayer.kt")
        val fn = body(world, "drawPhoto")
        assertTrue("照片读偏移", fn.contains("val photoOffset = photoElementOffsetAt(edge, t)"))
        assertTrue("横向平移窗口中心", fn.contains("centerDx = photoOffset.dx"))
        assertTrue("纵向平移窗口中心", fn.contains("centerDy = photoOffset.dy"))
        assertTrue("落画日志带横纵偏移", fn.contains("ox=") && fn.contains("oy="))
        val at = region(world, "photoElementOffsetAt")
        assertTrue("走共用时间轴", at.contains("ElementOffsetTimeline.along"))
        assertTrue("息屏端取编辑器值", at.contains("aodElementOffset(ElementLayout.PHOTO)"))
        assertTrue("其余态归零", at.contains("ElementOffset.ZERO"))
    }

    /** 个性文字问候语偏移：按文字键读，叠加在漂移之外。 */
    @Test
    fun greetingConsumesTextOffset() {
        val layer = src("hook/aod/AodTransitionLayer.kt")
        val draw = body(layer, "drawGreeting")
        assertTrue("问候语读文字偏移", draw.contains("greetingElementOffset(now)"))
        assertTrue("纵向叠加", draw.contains("+ offset.dy * h"))
        assertTrue("横向叠加", draw.contains("w / 2f + offset.dx * w"))
        assertTrue("落画日志带横纵偏移", draw.contains("ox=") && draw.contains("oy="))
        val reader = body(layer, "greetingElementOffset")
        assertTrue("文字键取注册表", reader.contains("ElementLayout.TEXT"))
        assertTrue("按面取息屏键", reader.contains("EditSurface.AOD"))
    }

    /** 非场景款同样要拿到 api：问候语偏移按框架 prefs 读，缺 api 会恒 0。 */
    @Test
    fun nonSceneBindCarriesApi() {
        val fn = body(src("hook/aod/AodStageHook.kt"), "applyWorld")
        val idx = fn.indexOf("greeting = id == AodStyleCatalog.ID_TEXT")
        assertTrue("非场景分支存在", idx > 0)
        val seg = fn.substring(maxOf(0, idx - 400), idx)
        assertTrue("非场景 bindWorld 必须传 api", seg.contains("api = api"))
    }

    /** 边内曲线日志必须低节流采样：2s 节流会吞掉整条边，E2 无法判偏移过渡。 */
    @Test
    fun edgeClockCurveLoggedPerFrameWindow() {
        val fn = body(src("hook/aod/AodStageHook.kt"), "applyClockAnchor")
        assertTrue("低节流采样", fn.contains("logFast(\n            \"stage-clock-curve\""))
        assertFalse("不得用 2s 节流", fn.contains("logThrottled(\n            \"stage-clock-curve\""))
    }

    /** 镜片边内同样按时间轴过渡：息屏端取编辑器值，其余态归零。 */
    @Test
    fun lensOffsetInterpolatesAcrossEdge() {
        val fn = region(src("hook/aod/AodWorldLayer.kt"), "lensElementOffsetAt")
        assertTrue("走共用时间轴", fn.contains("ElementOffsetTimeline.along"))
        assertTrue("息屏端取编辑器值", fn.contains("state == SceneState.AOD) lensElementOffset()"))
        assertTrue("其余态归零", fn.contains("ElementOffset.ZERO"))
    }
}
