package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.EditLayoutSolver
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ExtraPillMath
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.PillPlacement
import com.coloros16.liquidglass.engine.edit.PillType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 大丸超过 2 个：系统两槽之外必须由自绘层补画并接管点击。
 *
 * 判据源头是 `PillPlacementApply` 的映射（最左/最右各一个），自绘集合必须与它互斥且互补。
 */
class ExtraPillMathTest {

    private fun read(path: String): String = File(path).readText()

    @Test
    fun `默认两个大丸全部归系统槽，自绘为空`() {
        val settings = LockLayoutSettings.defaults(EditSurface.LOCK)
        val pills = settings.pills()
        assertEquals(2, pills.size)
        val (left, right) = ExtraPillMath.systemSlots(pills)
        assertTrue(left != null && left!!.typeId == PillType.FLASHLIGHT.id)
        assertTrue(right != null && right!!.typeId == PillType.CAMERA.id)
        assertTrue(ExtraPillMath.extras(pills).isEmpty())
    }

    @Test
    fun `新增第三个起进自绘集合，且不在系统槽里`() {
        val settings = LockLayoutSettings.defaults(EditSurface.LOCK)
        settings.setPill(PillPlacement(PillType.DIAL.id, x = 0.5f, y = 0.88f))
        settings.setPill(PillPlacement(PillType.SCAN.id, x = 0.35f, y = 0.88f))
        val pills = settings.pills()
        val extras = ExtraPillMath.extras(pills)
        assertEquals(listOf(PillType.DIAL.id, PillType.SCAN.id).sorted(), extras.map { it.typeId }.sorted())
        val (left, right) = ExtraPillMath.systemSlots(pills)
        for (pill in extras) {
            assertTrue(pill !== left)
            assertTrue(pill !== right)
        }
    }

    /** 与 PillPlacementApply 同一条映射：左半屏最左配 start，右半屏最右配 end。 */
    @Test
    fun `最左最右映射与系统落位同源`() {
        val pills = listOf(
            PillPlacement(PillType.FLASHLIGHT.id, x = 0.30f, y = 0.88f),
            PillPlacement(PillType.DIAL.id, x = 0.10f, y = 0.88f),
            PillPlacement(PillType.CAMERA.id, x = 0.90f, y = 0.88f),
            PillPlacement(PillType.PAY.id, x = 0.70f, y = 0.88f),
        )
        val (left, right) = ExtraPillMath.systemSlots(pills)
        assertEquals(PillType.DIAL.id, left?.typeId)
        assertEquals(PillType.CAMERA.id, right?.typeId)
        assertEquals(
            listOf(PillType.FLASHLIGHT.id, PillType.PAY.id).sorted(),
            ExtraPillMath.extras(pills).map { it.typeId }.sorted(),
        )
    }

    @Test
    fun `命中只认圆内，重叠取最近`() {
        val w = 1080f
        val h = 2376f
        val rect = EditLayoutSolver.Rect()
        val a = PillPlacement(PillType.DIAL.id, x = 0.40f, y = 0.88f)
        val b = PillPlacement(PillType.SCAN.id, x = 0.44f, y = 0.88f)
        val pills = listOf(a, b)
        val d = EditLayoutSolver.pillDiameterPx(w, h, 1f)

        assertSame(a, ExtraPillMath.hit(pills, 0.40f * w, 0.88f * h, w, h, rect))
        assertSame(b, ExtraPillMath.hit(pills, 0.44f * w, 0.88f * h, w, h, rect))
        assertNull(ExtraPillMath.hit(pills, 0.40f * w + d, 0.88f * h, w, h, rect))
        assertNull(ExtraPillMath.hit(pills, 0.0f, 0.0f, w, h, rect))
    }

    @Test
    fun `尺寸未就绪时不命中`() {
        val rect = EditLayoutSolver.Rect()
        val pill = PillPlacement(PillType.DIAL.id, x = 0.5f, y = 0.5f)
        assertNull(ExtraPillMath.hit(listOf(pill), 0f, 0f, 0f, 0f, rect))
    }

    @Test
    fun `停用的槽不进自绘集合`() {
        val settings = LockLayoutSettings.defaults(EditSurface.LOCK)
        settings.setPill(PillPlacement(PillType.DIAL.id, enabled = false, x = 0.5f, y = 0.88f))
        assertTrue(ExtraPillMath.extras(settings.pills()).isEmpty())
    }

    @Test
    fun `新增槽可删且落盘后不再回来，默认槽拒删`() {
        val settings = LockLayoutSettings.defaults(EditSurface.LOCK)
        settings.setPill(PillPlacement(PillType.DIAL.id, x = 0.5f, y = 0.88f))
        assertEquals(3, settings.pills().size)
        assertTrue("新增槽可删", settings.removePill(PillType.DIAL.id))
        assertTrue(ExtraPillMath.extras(settings.pills()).isEmpty())
        assertTrue("默认槽拒删", !settings.removePill(PillType.FLASHLIGHT.id))
        assertEquals(2, settings.pills().size)

        val again = LockLayoutSettings.parse(settings.toText(), EditSurface.LOCK)
        assertEquals(2, again.pills().size)
        assertNull(again.pill(PillType.DIAL.id))
    }

    @Test
    fun `面板给新增槽留了移除入口`() {
        val panel = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodInlineEditPanel.kt")
        assertTrue("移除文案", panel.contains("settings_aod_edit_pill_remove"))
        assertTrue("落库", panel.contains("layout.removePill(typeId)"))
    }

    // ---------------------------------------------------------------- 接线契约

    @Test
    fun `hook 挂自绘层并在无样式世界时也生效`() {
        val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        val applyStatic = body(stage, "applyStatic")
        assertTrue("静止态必须挂自绘层", applyStatic.contains("applyExtraPills(layer, state)"))
        assertTrue("自绘层只属锁屏面", stage.contains("LockOnlyLayerPolicy.Kind.PILLS"))
        assertTrue("层类型", stage.contains("ExtraPillLayer(host.context)"))
        assertTrue("撤层", stage.contains("private fun releaseExtraPills()"))
        assertTrue("孤儿清扫", stage.contains("sweepTagged(host.rootView ?: host, EXTRA_PILL_LAYER_TAG)"))
        assertTrue("密码盘让位", stage.contains("extraPillLayer?.alpha = if (visible) 0f else 1f"))
    }

    @Test
    fun `自绘层画法与预览同源且点按有落点`() {
        val layer = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/ExtraPillLayer.kt")
        assertTrue("图标走共用画笔", layer.contains("PillGlyphPainter.draw("))
        assertTrue("命中走共用求值", layer.contains("ExtraPillMath.hit("))
        assertTrue("圆外不吃事件", layer.contains("?: return false"))
        assertTrue("点击回调", layer.contains("onTap?.invoke(down)"))
        assertTrue("换内容也要重画", layer.contains("key == contentKey"))
        assertTrue("日志带内容", layer.contains("append('=').append(contentOf(pill.typeId))"))

        val actions = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/ExtraPillActions.kt")
        for (pkg in listOf(
            "com.oplus.camera", "com.coloros.soundrecorder", "com.coloros.calculator",
            "com.coloros.ocrscanner", "com.oplus.securepay",
        )) {
            assertTrue("缺少 $pkg 落点", actions.contains(pkg))
        }
        assertTrue("手电筒", actions.contains("setTorchMode("))
        assertTrue("拨号", actions.contains("Intent.ACTION_DIAL"))
        assertTrue("扫一扫按约定 action", actions.contains("coloros.intent.action.SCANNER_MAIN_PAGE"))
        assertTrue("收付款按约定 action", actions.contains("oplus.intent.action.SECURE_PAY"))
        assertTrue("缺落点要留痕", actions.contains("pill-action-miss-"))
    }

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
}
