package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 可编辑内容跟着自己的图层走。
 *
 * 修前小组件与大丸在整幅画完之后统一叠一层，既不吃层的位移缩放、也不吃层的可见度，
 * 还只按当前态取布局 ⇒ 调过位置后交接时内容与画面错位，落位瞬间再跳一次。
 */
class AodContentHandoverContractTest {

    private fun delegate(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewEditDelegate.kt",
    ).readText()

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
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

    /** 内容绘制入口按显式态取布局，两层各画自己的。 */
    @Test
    fun contentDrawTakesExplicitSurfaceState() {
        val fn = body(delegate(), "drawContent")
        assertTrue("收显式态", fn.contains("surfaceState: SceneState"))
        assertTrue("布局按显式态", fn.contains("val s = settingsOf(surfaceState) ?: return"))
        assertTrue("小组件按显式态", fn.contains("drawWidgets(canvas, s, w, h, surfaceState, record = current)"))
        assertTrue("大丸只属于锁屏", fn.contains("if (surfaceState == SceneState.LOCK) drawPills(canvas, s, w, h, record = current)"))
    }

    /** 命中框只记当前态那一份，两层同帧绘制不会互相覆盖。 */
    @Test
    fun hitRectsRecordOnlyAmbientState() {
        val fn = body(delegate(), "drawContent")
        assertTrue("当前态判定", fn.contains("val current = surfaceState == state"))
        assertTrue("清空也只在当前态", fn.contains("if (current) {"))
        assertTrue(
            "小组件命中框受控",
            body(delegate(), "drawWidgets").contains("if (record) widgetRects.add("),
        )
        assertTrue(
            "大丸命中框受控",
            body(delegate(), "drawPills").contains("if (record) pillRects.add("),
        )
    }

    /** 编辑层只画选中框与参考线，不再重复画内容。 */
    @Test
    fun editingLayerDrawsChromeOnly() {
        val fn = body(delegate(), "drawEditing")
        assertTrue("选中框", fn.contains("drawSelection(canvas, s, w, h)"))
        assertTrue("参考线", fn.contains("drawGuides(canvas, w, h)"))
        assertFalse("不画小组件", fn.contains("drawWidgets("))
        assertFalse("不画大丸", fn.contains("drawPills("))
    }

    /** 内容由各态图层在自身变换与可见度内调用。 */
    @Test
    fun contentIsDrawnInsideEachStateLayer() {
        val src = preview()
        assertTrue(
            "息屏层画息屏内容",
            body(src, "drawAod").contains("editDelegate.drawContent(canvas, w, h, SceneState.AOD)"),
        )
        assertTrue(
            "锁屏层画锁屏内容",
            body(src, "drawLockOverlay").contains("editDelegate.drawContent(canvas, w, h, SceneState.LOCK)"),
        )
        val lock = body(src, "drawLockOverlay")
        val veil = lock.indexOf("canvas.saveLayerAlpha")
        val content = lock.indexOf("editDelegate.drawContent")
        assertTrue("可见度在内容之前建立", veil >= 0 && content > veil)
        assertTrue("内容画完才收层", lock.indexOf("canvas.restoreToCount(layer)") > content)
    }

    /** 场景样式的锁屏内容同样走这条入口（各锁屏层共用）。 */
    @Test
    fun sceneLockLayersShareTheSameContentEntry() {
        val src = preview()
        assertEquals(
            "锁屏层入口数",
            8,
            Regex("""drawLockOverlay\((canvas|off),""").findAll(src).count(),
        )
        assertEquals(
            "内容只由 drawLockOverlay 统一画",
            1,
            Regex("""editDelegate\.drawContent\(canvas, w, h, SceneState\.LOCK\)""").findAll(src).count(),
        )
    }

    /** 场景样式的息屏内容按息屏轨道可见度叠在世界之上。 */
    @Test
    fun scenePathAodContentFollowsAodAlpha() {
        val src = preview()
        assertTrue("取息屏轨道", src.contains("val aodContent = layers.aodAlpha"))
        assertTrue("按轨道建层", src.contains("(aodContent * 255f).toInt()"))
        assertTrue("画息屏内容", src.contains("editDelegate.drawContent(canvas, pw, ph, SceneState.AOD)"))
    }

    /** 阳性对照：修前内容画在所有图层之外，只有一次整幅叠层。 */
    @Test
    fun positiveControlOldContentWasDrawnOutsideEveryLayer() {
        val src = preview()
        assertFalse("整幅叠层已移除", src.contains("editDelegate.draw(canvas, pw, ph)"))
        assertTrue("改为只画编辑层", src.contains("editDelegate.drawEditing(canvas, pw, ph)"))
        val onDraw = body(src, "onDraw")
        assertTrue(
            "编辑层在整幅绘制之后",
            onDraw.indexOf("editDelegate.drawEditing") > onDraw.indexOf("drawSceneWorld"),
        )
    }

    /** 用户偏移只应用一次：位置只由配置解析器算，不在绘制时再加位移。 */
    @Test
    fun userOffsetAppliedOnce() {
        val fn = body(delegate(), "drawWidgets")
        assertTrue("位置来自配置解析", fn.contains("val rect = widgetRect(widget, w, h, surface)"))
        assertFalse("不得再叠加平移", fn.contains("canvas.translate"))
        assertFalse("不得再叠加偏移", fn.contains("offsetX") || fn.contains("offsetY"))
        val pill = body(delegate(), "drawPills")
        assertTrue("大丸同样只解析一次", pill.contains("val rect = pillRect(pill, w, h)"))
        assertFalse("大丸不得再叠加平移", pill.contains("canvas.translate"))
    }

    /** 内容绘制不得轮询。 */
    @Test
    fun contentPathHasNoPolling() {
        for (name in listOf("drawContent", "drawEditing", "drawWidgets", "drawPills")) {
            val fn = body(delegate(), name)
            assertFalse("$name 不得 sleep", fn.contains("Thread.sleep"))
            assertFalse("$name 不得自调度", fn.contains("postDelayed"))
        }
    }
}
