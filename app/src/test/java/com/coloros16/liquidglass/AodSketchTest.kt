package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodSketch
import com.coloros16.liquidglass.engine.AodSketch.Dot
import com.coloros16.liquidglass.engine.AodSketch.Stroke
import com.coloros16.liquidglass.engine.GalaxyLight
import com.coloros16.liquidglass.engine.HandPaintGeometry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodSketchTest {
    private val lines = listOf(
        Stroke(2, 0, listOf(Dot(0, 99), Dot(800, 734), Dot(1024, 1))),
        Stroke(5, 2, listOf(Dot(512, 512))),
    )

    @Test fun saveAndEditPreserveStrokeBreaksWidthsColorsAndDots() {
        val value = AodSketch.encode(lines)
        val copy = AodSketch.decode(value)
        assertEquals(lines, copy)
        assertEquals(value, AodSketch.encode(copy))
        val silks = AodSketch.silks(copy)
        assertEquals(2, silks.size)
        assertEquals(8f, silks.first().brushLineWidth, 0f)
        assertEquals(30f, silks.last().brushLineWidth, 0f)
        assertEquals(1024f, silks.first().points.last().x, 0f)
        assertEquals(2, silks.last().points.size)
        assertEquals(1f, silks.last().points.first().a, 0f)
        assertTrue(silks.all { it.enabled && !it.mirror && it.rotates == 1 && it.spirals == 1 })
        val windows = HandPaintGeometry.silkWindows(silks)
        assertEquals(windows[0].frames, windows[1].startFrame)
    }

    @Test fun invalidOrOversizeDataHasNoPartialArtwork() {
        val value = AodSketch.encode(lines)
        for (bad in listOf("", "s2.AAAA", "s1.!!!!", value.dropLast(4), "s1." + "x".repeat(24001))) {
            assertTrue(AodSketch.decode(bad).isEmpty())
        }
        val invalid = listOf(lines[0].copy(color = 7), lines[0].copy(width = -1),
            lines[0].copy(points = emptyList()), lines[0].copy(points = listOf(Dot(-1, 16))))
        invalid.forEach { assertTrue(runCatching { AodSketch.encode(listOf(it)) }.isFailure) }
        assertTrue(runCatching { AodSketch.encode(List(129) { lines.last() }) }.isFailure)
        assertTrue(runCatching { AodSketch.encode(listOf(Stroke(1, 1, List(4097) { Dot(0, 0) }))) }.isFailure)
    }

    @Test fun largestValidSketchFitsTransport() {
        val full = List(128) { n -> Stroke(n % 6, n % 3, List(32) { Dot(n, it) }) }
        val encoded = AodSketch.encode(full)
        assertTrue(encoded.length < 24000)
        assertEquals(full, AodSketch.decode(encoded))
    }

    @Test fun switchingBetweenDrawingsWithinTheSameStyleReplacesTheOldPath() {
        val previous = AodSketch.applied
        try {
            val value = AodSketch.encode(lines)
            AodSketch.applied = value
            val first = AodSketch.active
            AodSketch.applied = value
            assertTrue(first === AodSketch.active)
            AodSketch.applied = AodSketch.encode(lines.reversed())
            assertFalse(first === AodSketch.active)
            assertEquals(512f, AodSketch.active!!.first().points.first().x, 0f)
            AodSketch.applied = ""
            assertTrue(AodSketch.active == null)
            assertTrue(AodSketch.sample.first().points.size > 2)
        } finally {
            AodSketch.applied = previous
        }
    }

    @Test fun blackLocalBackgroundAndStarlightDisappearDuringUnlock() {
        assertEquals(255, AodSketch.shade(1f))
        assertEquals(128, AodSketch.shade(.5f))
        assertEquals(0, AodSketch.shade(0f))
        assertEquals(1f, GalaxyLight.weight(5, 1f), 0.0001f)
        assertTrue(GalaxyLight.weight(5, .75f) in .01f..0.99f)
        assertEquals(0f, GalaxyLight.weight(5, 0f), 0f)
        for (style in 1..4) assertEquals(0f, GalaxyLight.weight(style, 1f), 0f)
    }

    @Test fun bothConfigurationEntrypointsAndBothRenderersShareTheSketch() {
        val root = File("src/main/kotlin/com/coloros16/liquidglass")
        for (name in listOf("AodDisplayController", "AodConfigsController")) {
            val source = root.resolve("ui/aod/$name.kt").readText()
            val call = if (name == "AodDisplayController") "applyProfile(draftId, configId, draftSketch)"
                else "applyProfile(config.styleId, config.id, config.sketch)"
            assertTrue(source.contains(call))
        }
        val activity = root.resolve("ui/SettingsActivity.kt").readText()
        assertEquals(2, activity.split("applyProfile = ::applyWallpaperProfile").size - 1)
        assertTrue(activity.contains("edit.putString(Prefs.KEY_ALIVE_AOD_SKETCH, sketch)"))
        assertTrue(activity.contains("publish(xmlPrefs, true)"))
        assertTrue(activity.contains("publish(it, false)"))
        for (file in listOf("ui/aod/AodPreviewView.kt", "hook/aod/AodWorldLayer.kt")) {
            val source = root.resolve(file).readText()
            assertTrue(source.contains("AodSketch.shade("))
            assertTrue(source.contains("GalaxyLight.weight("))
            assertTrue(source.contains("AodSketch.sample"))
        }
    }
}
