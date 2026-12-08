package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 预览侧元素偏移消费契约：注册表驱动、只叠加不替换、只消费已接渲染通道的元素。
 *
 * 渲染侧清单以 hook 侧为准：clock（AOD/LOCK 两面）、lens（启航 AOD）、paint（手绘笔迹）、
 * text（个性文字问候语）、photo（照片网格中心）已接；subject 尚无独立变换通道，预览不得先消费。
 */
class ElementLayoutPreviewContractTest {

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    @Test
    fun previewReadsRegistryOffsetsWithTransientOverride() {
        val src = preview()
        assertTrue("实时覆盖入口", src.contains("fun setElementOffsetsOverride(offsets: Map<String, ElementOffset>?)"))
        assertTrue("读已保存偏移", src.contains("ElementOffsetStore.read(context, surface, styleId, elementId)"))
        assertTrue("覆盖优先于落盘值", src.contains("elementOffsetsOverride?.get(elementId)"))
        assertTrue("两面分开取键", src.contains("EditSurface.AOD") && src.contains("EditSurface.LOCK"))
        assertTrue("边内插值走共用引擎件", src.contains("ElementOffsetTimeline.along(effEdge, effT, scene)"))
        assertFalse("预览不得自己再写一套插值", src.contains("SystemSceneMotion.clockCurve(effEdge).map(effT"))
    }

    /** 非场景样式与人像款同样消费时钟偏移：布局页拖了必须有反应。 */
    @Test
    fun nonSceneAndPortraitPathsConsumeClockOffset() {
        val src = preview()
        assertTrue("非场景息屏平移时钟", src.contains("val clockOff = stateOffset(ElementLayout.CLOCK, SceneState.AOD)"))
        assertTrue("非场景锁屏平移时钟", src.contains("val lockClockOff = stateOffset(ElementLayout.CLOCK, SceneState.LOCK)"))
        assertTrue("平移量按屏宽归一", src.contains("canvas.translate(clockOff.dx * w, (clockOff.dy + clockDrift) * h)"))
        assertTrue("非场景漂移同样冻结编辑态", src.contains("val clockDrift = if (driftFrozen()) 0f else AodDrift.offsetY"))
        assertTrue("人像款叠加横偏移", src.contains("cx = center[0] + elemOff.dx * w"))
        assertTrue("人像款叠加纵偏移", src.contains("cy = center[1] + elemOff.dy * h"))
    }

    @Test
    fun clockAndLensConsumeOffset() {
        val src = preview()
        assertTrue("时钟取注册表偏移", src.contains("elementOffsetAt(ElementLayout.CLOCK, effEdge, effT)"))
        assertTrue("时钟偏移叠加到姿态中心", src.contains("pose.centerX + off.first + elemOff.dx"))
        assertTrue("时钟纵向同样叠加", src.contains("pose.centerY + off.second + elemOff.dy + drift"))
        assertTrue("镜片取注册表偏移", src.contains("elementOffsetAt(ElementLayout.LENS, effEdge, effT)"))
        assertTrue("镜片圆心叠加", src.contains("lensCenter.first + lensOff.dx"))
        assertTrue("镜片纵向叠加", src.contains("lensCenter.second + lensOff.dy + sailDrift"))
    }

    @Test
    fun unconnectedElementsAreNotConsumed() {
        val src = preview()
        assertFalse("人像主体尚无独立变换通道", src.contains("ElementLayout.SUBJECT"))
        assertTrue("照片已接偏移", src.contains("elementOffsetAt(ElementLayout.PHOTO, effEdge, effT)"))
        assertTrue("笔迹已接偏移", src.contains("elementOffsetAt(ElementLayout.PAINT, effEdge,"))
        assertTrue("问候语已接偏移", src.contains("stateOffset(ElementLayout.TEXT, SceneState.AOD)"))
    }

    /** 照片偏移必须同时进渲染器 uCenter 与内容窗口，否则锁屏/桌面内容裁切位置对不上。 */
    @Test
    fun photoOffsetShiftsRendererCenterAndContentWindow() {
        val src = preview()
        assertTrue("渲染器中心按偏移平移", src.contains("centerDx = photoOff.dx"))
        assertTrue("渲染器纵向中心按偏移平移", src.contains("centerDy = photoOff.dy"))
        assertTrue("内容窗口同口径平移", src.contains("ContentWindow.photo(photoMotion.v, w, h, contentWindow, photoOff.dx, photoOff.dy)"))
        assertTrue("照片基位跟内容锚点", src.contains("if (elementId == ElementLayout.PHOTO)"))
        assertTrue("基位取世界中心", src.contains("WorldCenterPolicy.photoCenter(it.contentAnchor)"))
        val spec = File("src/main/kotlin/com/coloros16/liquidglass/engine/edit/ElementLayout.kt").readText()
        assertTrue("照片基位=内容锚点纵向比例", spec.contains("PHOTO, \"照片\", 0.5f, 0.435f"))
        val ctl = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt",
        ).readText()
        val fn = ctl.substringAfter("private fun renderedElements()")
            .substringBefore("private fun enterElementEdit()")
        assertTrue("照片放开可拖", fn.contains("ElementLayout.PHOTO"))
    }

    /** 笔迹与文字的基位必须与各自绘制口径同源，否则选框套不准元素。 */
    @Test
    fun paintAndTextBaseCentersMatchDrawing() {
        val src = preview()
        assertTrue("笔迹/文字基位取注册表", src.contains("ElementLayout.spec(EditSurface.AOD, styleId, elementId)"))
        val spec = File("src/main/kotlin/com/coloros16/liquidglass/engine/edit/ElementLayout.kt").readText()
        assertTrue("笔迹基位=官方画布中心比例", spec.contains("PAINT, \"笔迹\", 0.5f, 0.2955f"))
        assertTrue("文字基位=问候语落点", spec.contains("TEXT, \"文字\", 0.5f, 0.34f"))
        assertTrue("笔迹矩形按偏移平移", src.contains("HandPaintSource.CENTER_Y + drift + offset.dy"))
        assertTrue("笔迹横移按屏宽归一", src.contains("0.5f + offset.dx"))
        assertTrue("问候语叠加纵向偏移", src.contains("greetingDrift * h + greetingOff.dy * h"))
        assertTrue("问候语叠加横向偏移", src.contains("w / 2f + greetingOff.dx * w"))
        val ctl = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt",
        ).readText()
        val fn = ctl.substringAfter("private fun renderedElements()")
            .substringBefore("private fun enterElementEdit()")
        assertTrue("笔迹放开可拖", fn.contains("ElementLayout.PAINT"))
        assertTrue("文字放开可拖", fn.contains("ElementLayout.TEXT"))
    }

    /** 选框必须按手机框换算：归一化坐标是手机框口径，控件里还带上下留白。 */
    @Test
    fun selectionOverlayUsesPhoneFrameCoordinates() {
        val overlay = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/ElementLayoutOverlayView.kt",
        ).readText()
        assertTrue("必须有手机框注入口", overlay.contains("var contentRect: RectF? = null"))
        assertTrue("选框位置按手机框左边界换算", overlay.contains("a.left + (cx - halfW) * a.width()"))
        assertTrue("选框纵向按手机框换算", overlay.contains("a.top + (cy - halfH) * a.height()"))
        assertTrue("拖拽位移按手机框宽归一", overlay.contains("dx / a.width().coerceAtLeast(1f)"))
        assertTrue("拖拽位移按手机框高归一", overlay.contains("dy / a.height().coerceAtLeast(1f)"))
        val ctl = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt",
        ).readText()
        assertTrue("进编辑态注入手机框", ctl.contains("elementOverlay.contentRect = RectF().also { preview.phoneBounds(it) }"))
        assertTrue("基值中心与绘制同源", ctl.contains("preview.elementBaseCenter(state, id)"))
        val src = preview()
        assertTrue("预览暴露手机框", src.contains("fun phoneBounds(out: RectF)"))
        assertTrue("时钟基值取布局配置", src.contains("editDelegate.clockBaseCenter(state)"))
        assertTrue("人像款基值走官方左上位", src.contains("portraitClockBase()?.let { return it }"))
        assertTrue("人像基值与绘制同源", src.contains("PortraitSource.clockCenterPx(density * uiScale"))
        val delegate = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewEditDelegate.kt",
        ).readText()
        assertTrue("delegate 提供归一化基值", delegate.contains("fun clockBaseCenter(state: SceneState)"))
        assertTrue("基值按手机框宽高归一", delegate.contains("c.first / w to c.second / h"))
    }

    /** 非场景样式的缺省锚点必须与 hook / 独立编辑页同源，不得在预览里再立一套常数。 */
    @Test
    fun nonSceneAnchorsFallBackToEngineBase() {
        val ctl = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt",
        ).readText()
        val fn = ctl.substringAfter("private fun sceneSpecAnchor(")
            .substringBefore("private fun currentLayout(")
        assertTrue("息屏回落到编辑基线", fn.contains("ClockAnchorCompose.baseOf(EditSurface.AOD)"))
        assertTrue("锁屏回落到编辑基线", fn.contains("ClockAnchorCompose.baseOf(EditSurface.LOCK)"))
        assertFalse("不得再给裸缺省锚点 0.5/0.5", fn.contains("ClockAnchor()"))
        assertFalse("不得再本地写锁屏缺省位", fn.contains("0.205f"))
        assertFalse("不得再本地写息屏缺省位", fn.contains("0.50f"))
        val src = preview()
        assertTrue("预览无布局分支同样取编辑基线", src.contains("ClockAnchorCompose.baseOf(EditSurface.AOD)"))
        assertTrue("息屏横轴也不写 w/2f", src.contains("w * aodBase.centerX"))
        assertFalse("预览锁屏缺省位不再写死 0.205", src.contains("h * 0.205f"))
    }

    /** 只读预览不得画编辑辅助（参考线/通知区虚线）：原生锁屏没有这条线。 */
    @Test
    fun readOnlyPreviewDrawsNoEditChrome() {
        val delegate = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewEditDelegate.kt",
        ).readText()
        val fn = delegate.substringAfter("fun drawEditing(")
            .substringBefore("fun drawClockOverride(")
        assertTrue("只读时不画选框与参考线", fn.contains("if (!interactive) return"))
        assertTrue("只读时仍更新钟框", fn.contains("measureClockBounds(s, w, h)"))
    }

    /** 预览静态钟要乘锚点缩放（锁屏 0.62），否则比真机自绘钟大 1.6 倍。 */
    @Test
    fun previewConsumesAnchorScale() {
        val delegate = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewEditDelegate.kt",
        ).readText()
        assertTrue("锚点缩放注入口", delegate.contains("var anchorScaleOf: ((SceneState) -> Float)?"))
        assertTrue("与用户缩放相乘", delegate.contains("s.clockScale * (anchorScaleOf?.invoke(surfaceState) ?: 1f)"))
        assertTrue("绘制走合成缩放", delegate.contains("clockScaleOf(s, surfaceState)"))
        assertTrue("命中框同源", delegate.contains("fontPx(w, h, clockScaleOf(s, state))"))
        val ctl = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt",
        ).readText()
        assertTrue("控制器接同一份锚点缩放", ctl.contains("delegate.anchorScaleOf = { state -> sceneSpecAnchor(state).scale }"))
        val edit = File(
            "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodEditController.kt",
        ).readText()
        assertTrue("独立编辑页无契约也走基线", edit.contains("ClockAnchorCompose.baseOf(surface)"))
        assertTrue("编辑页接锚点缩放", edit.contains("view.anchorScale = anchorOfSurface()?.scale ?: 1f"))
    }

    /** 阳性对照：用控件宽归一，拖 80px 真机只走 ~46px（留白比例吃掉位移）。 */
    @Test
    fun positiveControlViewWidthShrinksDragDistance() {
        val phoneW = 618f
        val viewW = 1080f
        val drag = 80f
        val correct = drag / phoneW
        val wrong = drag / viewW
        assertTrue("控件口径明显偏小", correct > wrong * 1.5f)
    }

    /** 阳性对照：偏移若被当作替换中心，姿态基值会被清掉。 */
    @Test
    fun positiveControlReplacingBaseWouldDropPose() {
        val pose = 0.435f
        val offset = 0.05f
        assertTrue("叠加", kotlin.math.abs((pose + offset) - 0.485f) < 1e-6f)
        assertTrue("替换会丢基值", kotlin.math.abs(offset - (pose + offset)) > 0.01f)
    }
}
