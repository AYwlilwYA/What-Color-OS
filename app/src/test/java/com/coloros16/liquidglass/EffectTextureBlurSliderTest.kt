package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectParams
import com.coloros16.liquidglass.engine.effect.EffectTextureCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 贴图档「模糊强度」滑杆：0 保持普通档，>0 切原版 `.Blur` 参数组，半径按比例放大。
 */
class EffectTextureBlurSliderTest {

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

    private fun read(path: String): String = File(path).readText()

    @Test
    fun `滑杆为 0 时保持普通档`() {
        for (spec in EffectTextureCatalog.all) {
            assertFalse(spec.effectId, EffectTextureCatalog.usesBlurVariant(spec, 0f))
            assertEquals(spec.effectId, spec.blurStep, EffectTextureCatalog.blurStep(spec, 0f))
            assertEquals(spec.effectId, spec.blurRadius, EffectTextureCatalog.blurRadius(spec, 0f))
            assertEquals(
                spec.effectId,
                EffectTextureCatalog.needsBlur(spec, false),
                EffectTextureCatalog.needsBlurAt(spec, 0f),
            )
        }
    }

    @Test
    fun `滑杆大于 0 时切原版模糊组`() {
        for (spec in EffectTextureCatalog.all) {
            assertTrue(spec.effectId, EffectTextureCatalog.usesBlurVariant(spec, 0.5f))
            assertEquals(spec.effectId, spec.blurredStep, EffectTextureCatalog.blurStep(spec, 0.5f))
            assertTrue(spec.effectId, EffectTextureCatalog.needsBlurAt(spec, 0.5f))
        }
    }

    @Test
    fun `半径按滑杆比例缩放且不小于 1`() {
        for (spec in EffectTextureCatalog.all) {
            assertEquals(spec.effectId, spec.blurredRadius, EffectTextureCatalog.blurRadius(spec, 1f))
            val half = EffectTextureCatalog.blurRadius(spec, 0.5f)
            val expect = Math.round(spec.blurredRadius * 0.5f).coerceAtLeast(1)
            assertEquals(spec.effectId, expect, half)
            assertTrue(spec.effectId, EffectTextureCatalog.blurRadius(spec, 0.01f) >= 1)
        }
    }

    @Test
    fun `无模糊组的档即使拉滑杆也不切`() {
        val spec = EffectTextureCatalog.all.first().copy(blurredStep = -1, blurredRadius = -1)
        assertFalse(EffectTextureCatalog.usesBlurVariant(spec, 1f))
        assertEquals(spec.blurStep, EffectTextureCatalog.blurStep(spec, 1f))
        assertEquals(spec.blurRadius, EffectTextureCatalog.blurRadius(spec, 1f))
    }

    @Test
    fun `参数表登记模糊强度且默认关闭`() {
        val spec = EffectParams.find(EffectParams.LOCK_WP_BLUR)
        assertTrue("必须登记 lock.wp.blur", spec != null)
        assertEquals(0f, spec!!.default, 0f)
        assertEquals(0f, spec.min, 0f)
        assertEquals(100f, spec.max, 0f)
        assertEquals(EffectParams.LOCK_WP_BLUR, spec.id)
    }

    @Test
    fun `hook 与预览都按滑杆取参数`() {
        val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
        assertTrue("hook 读模糊参数", stage.contains("EffectParams.LOCK_WP_BLUR"))
        assertTrue("hook 传给效果层", stage.contains("wallBlur = slot.wallBlur"))

        val preview = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
        assertTrue("预览有模糊强度字段", preview.contains("var lockWallpaperBlur: Float"))
        assertTrue("预览按滑杆取档", preview.contains("EffectTextureCatalog.usesBlurVariant(spec, wpBlur)"))

        val overlay = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodEffectOverlay.kt")
        val texture = body(overlay, "renderTexture")
        assertTrue("hook 渲染按滑杆取档", texture.contains("EffectTextureCatalog.usesBlurVariant(spec, blurAmount)"))
        assertTrue("糊底半径按滑杆", texture.contains("EffectTextureCatalog.blurRadius(spec, blurAmount)"))
    }

    @Test
    fun `设置页只在贴图档摆模糊滑杆`() {
        val ui = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSettingsUi.kt")
        assertTrue("按贴图档判定", ui.contains("EffectTextureCatalog.hasTexture(selectedId)"))
        assertTrue("摆出模糊参数", ui.contains("listOf(EffectParams.LOCK_WP_INTENSITY, EffectParams.LOCK_WP_BLUR)"))
        assertTrue("高级设置也有", ui.contains("AodItem.Param(EffectParams.LOCK_WP_BLUR)"))
    }

    @Test
    fun `模糊档厚度折射高光都换组`() {
        for (spec in EffectTextureCatalog.all) {
            assertTrue(
                spec.effectId,
                EffectTextureCatalog.thickness(spec, true) != spec.thickness ||
                    spec.blurThickness == spec.thickness,
            )
            assertEquals(spec.effectId, spec.blurThickness, EffectTextureCatalog.thickness(spec, true))
            assertEquals(spec.effectId, spec.blurRefractivity, EffectTextureCatalog.refractivity(spec, true))
            assertEquals(spec.effectId, spec.blurSpecular, EffectTextureCatalog.specular(spec, true))
        }
    }

    @Test
    fun `壁纸链缓存键带模糊强度`() {
        val hook = read("src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt")
        for (fn in listOf("private fun keyOf(", "private fun slotIdentity(")) {
            val at = hook.indexOf(fn)
            assertTrue("找不到 $fn", at >= 0)
            val span = hook.substring(at, minOf(hook.length, at + 400))
            assertTrue(
                "$fn 要带模糊强度（keyOf 经 slotIdentity 继承）",
                span.contains("\${slot.wallBlur}") || span.contains("slotIdentity(slot)"),
            )
        }
    }

    @Test
    fun `模糊滑杆不作用于非贴图档`() {
        assertFalse(EffectTextureCatalog.hasTexture(EffectCatalog.LOCK_WP_BLUR))
        assertFalse(EffectTextureCatalog.hasTexture(EffectCatalog.LOCK_WP_NONE))
        assertTrue(EffectTextureCatalog.hasTexture(EffectCatalog.LOCK_WP_GRID))
    }
}
