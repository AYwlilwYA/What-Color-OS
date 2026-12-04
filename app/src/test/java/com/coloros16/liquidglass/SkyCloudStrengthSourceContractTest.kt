package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneSkyMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 云层强度必须两侧同源：预览与 hook 都只能取 [SceneSkyMath] 常量，不许各写数值。 */
class SkyCloudStrengthSourceContractTest {

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    private fun hookSky(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodSkyRenderer.kt",
    ).readText()

    private fun previewCalls(src: String): List<String> =
        PREVIEW_CALL.findAll(src).map { it.groupValues[1].trim() }.toList()

    private fun hookCalls(src: String): List<String> =
        HOOK_CALL.findAll(src).map { it.groupValues[1].trim() }.toList()

    private fun takesConstant(arg: String): Boolean =
        arg.contains("SceneSkyMath.CLOUD_") || arg.endsWith("_STRENGTH")

    @Test
    fun previewPassesConstantsForBothCloudLayers() {
        val calls = previewCalls(preview())
        assertEquals("预览应有后层/前层两处云层调用", 2, calls.size)
        for (arg in calls) assertTrue("预览云层强度应取常量，实际传 $arg", takesConstant(arg))
    }

    @Test
    fun hookPassesConstantsForBothCloudLayers() {
        val calls = hookCalls(hookSky())
        assertEquals("hook 应有后层/前层两处云层调用", 2, calls.size)
        for (arg in calls) assertTrue("hook 云层强度应取常量，实际传 $arg", takesConstant(arg))
    }

    @Test
    fun hookAliasesAreDefinedFromSharedConstants() {
        val src = hookSky()
        assertTrue(src.contains("BACK_STRENGTH = SceneSkyMath.CLOUD_BACK_LAYER_STRENGTH"))
        assertTrue(src.contains("FRONT_STRENGTH = SceneSkyMath.CLOUD_FRONT_LAYER_STRENGTH"))
    }

    @Test
    fun sharedConstantsKeepSkyArtValues() {
        assertEquals(0.85f, SceneSkyMath.CLOUD_BACK_LAYER_STRENGTH, 0f)
        assertEquals(0.45f, SceneSkyMath.CLOUD_FRONT_LAYER_STRENGTH, 0f)
    }

    @Test
    fun scannerCatchesLiteralStrength() {
        val literal = "drawClouds(canvas, w, h, 0.85f, 0)"
        val calls = previewCalls(literal)
        assertEquals(1, calls.size)
        assertFalse(takesConstant(calls[0]))

        val hookLiteral = "SceneSkyMath.clouds(cloudBlobs, w, h, 0.45f, 1,"
        val hookCaptured = hookCalls(hookLiteral)
        assertEquals(1, hookCaptured.size)
        assertFalse(takesConstant(hookCaptured[0]))
    }

    private companion object {
        val PREVIEW_CALL = Regex("""drawClouds\(canvas,\s*w,\s*h,\s*([^,]+),\s*[01]\)""")
        val HOOK_CALL = Regex("""SceneSkyMath\.clouds\(\s*cloudBlobs,\s*w,\s*h,\s*([^,]+),\s*[01],""")
    }
}
