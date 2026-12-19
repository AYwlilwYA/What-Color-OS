package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.GlassFirstFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ControlCenterGlassSamplingTest {
    @Test
    fun privacyContainerRetainsGlassUntilItsLastPixelLeavesAndRecoversImmediately() {
        val positions = listOf(0, -43, -44, -71, -72, -73, -72, -71, -44, -43, 0)
        val visible = positions.map { top ->
            GlassFirstFrame.overlapsSource(32f, top / 2f, 160f, (top + 72) / 2f, 720f, 1584f)
        }
        assertEquals(listOf(true, true, true, true, false, false, false, true, true, true, true), visible)
    }

    @Test
    fun tileReenteringFromAnyEdgeNeedsOnlyOneScreenPixel() {
        fun visible(x: Int, y: Int) = GlassFirstFrame.overlapsSource(
            x / 2f, y / 2f, (x + 248) / 2f, (y + 248) / 2f, 720f, 1584f,
        )
        assertFalse(visible(1494, 1381))
        assertFalse(visible(1440, 1381))
        assertTrue(visible(1439, 1381))
        assertFalse(visible(-248, 1381))
        assertTrue(visible(-247, 1381))
        assertFalse(visible(64, -248))
        assertTrue(visible(64, -247))
        assertFalse(visible(64, 3168))
        assertTrue(visible(64, 3167))
    }

    @Test
    fun nonNotificationBuildAlsoPassesTheUncroppedRectangleToTheShader() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt").readText()
        val build = hook.substringAfter("private fun buildLiquidShader(")
            .substringBefore("resolveRenderSource(id, liveRegion, notification)")
        assertFalse(build.contains("liveRegion.top < 0f"))
        val resolve = hook.substringAfter("private fun resolveRenderSource(")
            .substringBefore("srcLeft = srcLeft.coerceIn")
        assertTrue(resolve.contains("val visible = GlassFirstFrame.overlapsSource("))
        val partial = resolve.substringAfter("if (visible && (srcLeft < 0f", "")
        assertTrue(partial.contains("val srcRect = RectF(srcLeft, srcTop, srcRight, srcBottom)"))
        assertTrue(partial.contains("return RenderSource(snap.bitmap, srcRect,"))
    }
}
