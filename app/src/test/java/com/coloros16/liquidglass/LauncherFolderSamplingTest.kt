package com.coloros16.liquidglass

import com.coloros16.liquidglass.hook.GlassFirstFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LauncherFolderSamplingTest {
    private val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/LauncherHook.kt").readText()

    @Test
    fun earlyLauncherInstallDefersReceiverRegistrationUntilApplicationExists() {
        assertTrue(hook.contains("mainHandler().post { bindLauncherContext() }"))
        assertTrue(hook.contains("bindLauncherContext(hostView)"))
        val body = hook.substringAfter("private fun bindLauncherContext(").substringBefore("\n    }")
        assertTrue(body.contains("if (launcherAppContext != null) return"))
        val bound = body.indexOf("launcherAppContext = context")
        assertTrue(bound > 0)
        assertTrue(body.indexOf("registerPowerSaveBroadcastReceiver()") > bound)
        assertTrue(body.indexOf("registerWallpaperChangedReceiver()") > bound)
    }

    @Test
    fun directNormalBackgroundRespectsCoverThemeAndGlobalGates() {
        val mount = hook.substringAfter("private fun mountFolderRoundImageView(").substringBefore("\n    }")
        assertTrue(mount.contains("mBaseDrawableFp == \"direct-blur\""))
        assertTrue(mount.contains("\"mDrawCoverDrawable\""))
        assertTrue(mount.contains("if (drawn) null else chain.proceed()"))
        val body = hook.substringAfter("private fun drawNormalFolder(").substringBefore("\n    }")
        val draw = body.indexOf("canvas.drawRoundRect(")
        assertTrue(draw > 0)
        for (gate in listOf("cover.getBoolean(view)", "GradientDrawable", "drawable.getDrawable(0).alpha",
            "canvas.isHardwareAccelerated", "isPowerSaveGlassOff()", "Prefs.glassEnabled(api)",
            "Prefs.RENDER_MODE_SF", "registerBlurRegion(view, view", "buildLiquidShader(view, bounds)")) {
            assertTrue(gate, body.indexOf(gate) in 0 until draw)
        }
        assertTrue(body.contains("retainOnFailure = false"))
        assertTrue(body.substringAfter("finally {").contains("normalFolderPaint.shader = null"))
        assertFalse(body.contains("invalidate("))
        assertFalse(body.contains("setImageDrawable("))
    }

    @Test
    fun directDrawableRequiresMatchingMethodAndPaintAfterLegacyMiss() {
        val resolve = hook.substringAfter("private fun resolveBaseDrawableClass(")
            .substringBefore("private fun isBaseDrawableFingerprint(")
        assertTrue(resolve.indexOf("resolveDirectBlurDrawable(classLoader)") > resolve.indexOf("if (!isLauncher17Plus())"))
        val probe = hook.substringAfter("private fun resolveDirectBlurDrawable(").substringBefore("\n    }")
        assertTrue(probe.contains("owner.superclass != Drawable::class.java"))
        assertTrue(probe.contains("owner.getDeclaredMethod(METHOD_DRAW_BLUR_SHADER, Canvas::class.java)"))
        assertTrue(probe.contains("checkedField(owner, \"blurShaderPaint\", Paint::class.java)"))
        assertTrue(probe.contains("Modifier.isStatic(draw.modifiers)"))
        assertTrue(probe.contains("VersionPool.notePatch(VersionPool.PKG_LAUNCHER"))
    }

    @Test
    fun directBitmapDrawingPreservesSystemFallbackAndRestoresPaint() {
        val body = hook.substringAfter("private fun mountDirectBitmapBlur(").substringBefore("\n    }")
        assertTrue(body.contains("!screenRegionMap.containsKey(System.identityHashCode(drawable))"))
        assertTrue(body.contains("!replaceShaderIfPossible(drawable)"))
        assertTrue(body.contains("canvas.drawPath(path, paint)"))
        assertTrue(body.substringAfter("finally {").contains("paint.shader = null"))
        assertTrue(body.substringAfter("finally {").contains("paint.alpha = alpha"))
        assertTrue(body.contains("if (drawn) null else chain.proceed()"))
    }

    @Test
    fun clippedAndScaledFoldersUseTheEntireTransformedHost() {
        val body = hook.substringAfter("private fun registerBlurRegion(")
            .substringBefore("screenRegionMap[key] = RegionEntry(")
        val folder = body.substringAfter("if (hostName == \"FolderIcon\") {", "")
            .substringBefore("} else {")
        assertTrue(folder.contains("hostView.transformMatrixToGlobal(matrix)"))
        assertTrue(folder.contains("matrix.mapRect(region)"))
        assertTrue(folder.contains("GlassFirstFrame.overlapsSource("))
        assertTrue(folder.substringAfter("GlassFirstFrame.overlapsSource(").contains("registerHostView(hostView)"))
        assertFalse(folder.contains("getGlobalVisibleRect"))
        assertFalse(folder.contains("kickMotionTracker"))
    }

    @Test
    fun retainPositiveIntersectionsAtBothSidesOfTheOldAreaThreshold() {
        fun visible(left: Float, width: Float, height: Float) =
            GlassFirstFrame.overlapsSource(left, 285f, left + width, 285f + height, 1440f, 3168f)
        assertFalse(visible(1498f, 600f, 600f))
        assertFalse(visible(-240f, 240f, 600f))
        assertTrue(visible(-235f, 240f, 600f))
        assertTrue(visible(1432f, 207f, 207f))
        assertTrue(visible(1411f, 511f, 511f))
        assertTrue(visible(1325f, 600f, 600f))
        assertTrue(visible(1319f, 600f, 600f))
        assertFalse(visible(1440f, 600f, 600f))
    }

    @Test
    fun wallpaperZoomDoesNotRescaleClippedFolderIntoTheFullViewport() {
        val zoom = hook.substringAfter("private fun zoomedRegionForWallpaper(")
            .substringBefore("out.left = out.left.coerceIn")
        assertTrue(zoom.contains("if (keepExtent) return out"))
        val glass = hook.substringAfter("private fun buildLiquidShader(")
            .substringBefore("private fun resolveRenderSource(")
        assertEquals(4, Regex("sourceSizeX = ").findAll(glass).count())
        assertEquals(4, Regex("sourceSizeY = ").findAll(glass).count())
    }
}
