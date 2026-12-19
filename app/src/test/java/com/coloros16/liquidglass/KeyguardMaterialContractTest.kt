package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.KeyguardGlassPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyguardMaterialContractTest {
    private fun source(name: String) =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/$name.kt").readText()

    @Test fun fullPanelFillsCanBeSeparated() {
        assertTrue(KeyguardGlassPolicy.widgetBackdrop(380, 190, 400, 200, true, false, false))
        assertTrue(KeyguardGlassPolicy.widgetBackdrop(400, 200, 400, 200, false, true, false))
        assertFalse(KeyguardGlassPolicy.widgetBackdrop(400, 200, 0, 0, true, true, false))
    }

    @Test fun preserveIconsTextAndLocalDecorations() {
        assertFalse(KeyguardGlassPolicy.widgetBackdrop(400, 200, 400, 200, false, true, true))
        assertFalse(KeyguardGlassPolicy.widgetBackdrop(80, 80, 400, 200, true, true, false))
        assertFalse(KeyguardGlassPolicy.widgetBackdrop(400, 200, 400, 200, false, false, false))
    }

    @Test fun glyphCoverageIsIndependentOfNativeRgbAndTransparentHolesStayEmpty() {
        val shader = source("KeyguardGlassMaterial").substringAfter("const val SOURCE")
        assertEquals(1, shader.split("uContent.eval").size - 1)
        assertTrue(shader.contains("return float(uContent.eval(q).a)"))
        assertTrue(shader.contains("alpha=glyphMask(p);"))
        assertTrue(shader.contains("if(alpha<0.001)return half4(0.0)"))
        assertTrue(shader.contains("uWallpaper.eval(source).rgb"))
        assertTrue(shader.contains("*half(alpha),half(alpha)"))
    }

    @Test fun themeDrawUsesOneNodeSubmissionPerSuccessfulFrame() {
        val draw = source("KeyguardGlyphDraw").substringAfter("fun draw(canvas:Canvas")
            .substringBefore("catch(error:Throwable)")
        assertEquals(1, draw.split("native(raw)").size - 1)
        assertEquals(1, draw.split("canvas.drawRenderNode(node)").size - 1)
        assertFalse(draw.contains("saveLayerAlpha"))
        assertTrue(draw.contains("node.setRenderEffect(effect)"))
    }

    @Test fun nativeEffectsAndBackgroundRemainAvailableForRestorationOnly() {
        val attachment = source("KeyguardGlassAttachment")
        assertFalse(attachment.contains("createChainEffect"))
        assertTrue(attachment.contains("if(role==KeyguardGlassPolicy.CARD)return null"))
        val restore = attachment.substringAfter("fun restore()")
        assertTrue(restore.contains("setEffect(v,originalEffect)"))
        assertTrue(restore.contains("v.background=originalBackground"))
        val draw = source("KeyguardGlassMaterial").substringAfter("override fun draw")
            .substringBefore("override fun getOutline")
        assertFalse(draw.contains("native"))
        assertTrue(draw.contains("canvas.drawRect(bounds,paint)"))
    }
}
