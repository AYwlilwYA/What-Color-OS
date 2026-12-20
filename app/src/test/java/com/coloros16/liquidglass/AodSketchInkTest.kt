package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodSketch
import com.coloros16.liquidglass.engine.AodSketch.Dot
import com.coloros16.liquidglass.engine.AodSketch.Stroke
import com.coloros16.liquidglass.engine.AodSketchInk
import com.coloros16.liquidglass.engine.HandPaintGeometry
import com.coloros16.liquidglass.engine.HandPaintMotion
import java.util.Base64
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodSketchInkTest {
    private val dots = listOf(Dot(425, 126), Dot(610, 234), Dot(663, 402), Dot(547, 665))
    private val ink = Stroke(4, 0, dots, 1)

    @Test fun keepPlainAndMixedInkDrawingsEditable() {
        val plain = Stroke(2, 1, dots)
        val old = AodSketch.encode(listOf(plain))
        assertTrue(old.startsWith("s1."))
        val mixed = AodSketch.decode(old) + ink
        val encoded = AodSketch.encode(mixed)
        assertTrue(encoded.startsWith("s2."))
        assertEquals(mixed, AodSketch.decode(encoded))
        val silks = AodSketch.silks(mixed)
        assertEquals(AodSketch.silks(listOf(plain)).first(), silks.first())
        assertEquals(1f, silks.last().brushLineWidth, 0f)
        assertEquals(10, HandPaintMotion.copiesOf(silks.last()))
        assertEquals(old, AodSketch.encode(mixed.take(1)))
    }

    @Test fun allShapesHaveTheExpectedMirrorRotationAndSpiralCounts() {
        val lines = (1..10).map { ink.copy(pattern = it) }
        val silks = AodSketch.silks(AodSketch.decode(AodSketch.encode(lines)))
        assertEquals(listOf(10, 6, 3, 2, 1, 12, 16, 18, 18, 24), silks.map(HandPaintMotion::copiesOf))
        assertEquals(listOf(1, 4, 8, 10), silks.indices.filter { silks[it].mirror }.map { it + 1 })
        assertEquals(listOf(1, 1, 1, 1, 1, 2, 4, 3, 3, 2), silks.map { it.spirals })
        for (silk in silks) {
            val angle = Math.toRadians(HandPaintMotion.copyAngleDeg(silk, 0).toDouble())
            dots.forEachIndexed { i, dot ->
                val x = silk.points[i].x - 512
                val y = silk.points[i].y - 512
                assertEquals(dot.x.toDouble(), 512 + x * cos(angle) - y * sin(angle), .001)
                assertEquals(dot.y.toDouble(), 512 + x * sin(angle) + y * cos(angle), .001)
            }
        }
    }

    @Test fun liveInkAndStoredReplayUseTheSameTranslucentTrails() {
        val pen = AodSketchInk.Pen(1, 4, 0)
        dots.forEach(pen::add)
        val live = pen.current().trails.map { it.toList() }
        val offline = AodSketch.silks(AodSketch.decode(AodSketch.encode(listOf(ink)))).single()
        assertEquals(offline, pen.finish(0, 3))
        assertEquals(live, offline.trails.map { it.take(dots.size) })
        assertTrue(offline.trails.isNotEmpty())
        assertTrue(offline.trails.all { it.size == offline.points.size })
        assertTrue(offline.trails.all { it[1].x != offline.points[1].x })
        assertTrue(offline.points.all { it.a in .01f..0.99f })
        assertTrue(offline.points.map { it.r }.distinct().size > 1)
        val windows = HandPaintGeometry.silkWindows(listOf(offline, offline))
        assertEquals(0f, HandPaintGeometry.silkProgress(.5f, windows[1], offline.totalFrames * 2), 0f)
    }

    @Test fun tapAndMaximumMixedTransportRemainValid() {
        val tap = AodSketch.silks(listOf(ink.copy(points = dots.take(1)))).single()
        assertFalse(HandPaintMotion.still(tap.points.first(), tap.points.last()))
        val full = List(128) { n -> Stroke(n % 9, n % 3, List(32) { Dot(n, it) }, n % 10 + 1) }
        val encoded = AodSketch.encode(full)
        assertTrue(encoded.length < 24000)
        assertEquals(full, AodSketch.decode(encoded))
        val broken = Base64.getDecoder().decode(encoded.substring(3))
        broken[2] = 11
        assertTrue(AodSketch.decode("s2." + Base64.getEncoder().encodeToString(broken)).isEmpty())
        assertTrue(runCatching { AodSketch.encode(listOf(ink.copy(color = 9))) }.isFailure)
    }
}
