package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.PanelBackdropPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PanelBackdropPolicyTest {
    private fun native(w: Int, h: Int, host: String? = null, mappedW: Float = 0f, mappedH: Float = 0f) =
        PanelBackdropPolicy.keepNative(host, 1440, 3168, w, h, mappedW, mappedH)

    @Test
    fun fullCanvasWithoutHostAndMappedBackdropsStayNative() {
        assertTrue(native(1440, 3168))
        assertTrue(native(1440, 3000, "preAgsCanvas"))
        assertTrue(native(800, 1640, mappedW = 1440f, mappedH = 3168f))
        assertTrue(PanelBackdropPolicy.keepNative(null, 3168, 1440, 3168, 1440, 0f, 0f))
    }

    @Test
    fun acceptsCardsEvenWhenOneAxisCoversScreen() {
        assertFalse(native(1312, 576, "NotificationBackgroundView"))
        assertFalse(native(1440, 300, "FullScreenBanner"))
        assertFalse(native(460, 3168, "VolumePanel"))
        assertFalse(native(1440, 300, mappedW = 460f, mappedH = 3168f))
        assertFalse(native(1440, 2851))
        assertTrue(native(1296, 2852))
    }

    @Test
    fun scrimIdentityDoesNotDependOnMeasuredSize() {
        assertTrue(native(0, 0, "ScrimView"))
        assertTrue(native(300, 100, "LightRevealScrim"))
        assertTrue(PanelBackdropPolicy.keepNative("ScrimView", 0, 0, 0, 0, 0f, 0f))
        assertFalse(PanelBackdropPolicy.keepNative(null, 0, 0, 10, 10, 10f, 10f))
    }

    @Test
    fun eachDrawPathChecksBeforeShaderOrSurfaceClaim() {
        val source = File("src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt").readText()
        for ((entry, local) in listOf(
            "tryRenderPreAgsDraw" to "val cachedShader",
            "replaceShaderIfPossible" to "current is RuntimeShader",
            "drawPreAgsDialogGlass" to "resolveRenderSource(",
            "drawSeedlingGlassOnCanvas" to "resolveRenderSource(",
        )) {
            val body = source.substringAfter("fun $entry(").substringBefore("\n    }")
            val check = body.indexOf("rejectPanelBackdrop(")
            assertTrue(entry, check >= 0)
            assertTrue(entry, check < body.indexOf("SfGlassChannel.claimForDraw("))
            assertTrue(entry, check < body.indexOf(local))
        }
        val guard = source.substringAfter("fun rejectPanelBackdrop(").substringBefore("\n    }")
        assertTrue(guard.contains("PanelBackdropPolicy.keepNative("))
        assertTrue(guard.contains("SfGlassChannel.forget(id)"))
        assertTrue(guard.contains("Resources.getSystem().displayMetrics"))
    }
}
