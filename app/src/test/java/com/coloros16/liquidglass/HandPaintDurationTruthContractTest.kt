package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.HandPaintFormat
import com.coloros16.liquidglass.engine.HandPaintGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandPaintDurationTruthContractTest {

    @Test
    fun deviceDrawingDurationFollowsFrameCount() {
        assertEquals(2_850L, HandPaintGeometry.replayDurationMs(7_840, 171))
        assertEquals(1_950L, HandPaintGeometry.replayDurationMs(13_001, 117))
    }

    @Test
    fun missingFramesFallsBackToPoints() {
        assertEquals(1_113L, HandPaintGeometry.replayDurationMs(7_840, 0))
        assertEquals(HandPaintGeometry.replayDurationMs(7_840), HandPaintGeometry.replayDurationMs(7_840, 0))
    }

    @Test
    fun frameDurationClampsToBounds() {
        assertEquals(HandPaintGeometry.REPLAY_MIN_MS, HandPaintGeometry.replayDurationMs(0, 1))
        assertEquals(HandPaintGeometry.REPLAY_MAX_MS, HandPaintGeometry.replayDurationMs(0, 200_000))
        assertTrue(HandPaintGeometry.REPLAY_FPS == 60)
    }

    @Test
    fun parserCarriesSilkFrameCount() {
        val text = """
            {"HandPaintedKaleidoscope":"2.0.0","TotalFrameCount":3,"Silks":[
              {"SilkID":0,"Enable":true,"StepsPerFrame":1,"TotalFrames":2,
               "CentralPointX":4,"CentralPointY":4,"Frames":[
                 {"Colors":[{"R":0,"G":1,"B":0,"A":1}],"PointsCounts":[{"PointsCount":1}],
                  "Steps":[{"Points":[{"X":1,"Y":2}]}]}
               ]}
            ]}
        """.trimIndent()

        val doc = HandPaintFormat.parse(text)
        assertEquals(1, doc.silks.size)
        assertEquals(2, doc.silks[0].totalFrames)
    }

    @Test
    fun silkFramesSumMatchesVendorTotal() {
        val text = """
            {"HandPaintedKaleidoscope":"2.0.0","Silks":[
              {"SilkID":0,"Enable":true,"StepsPerFrame":1,"TotalFrames":69,
               "Frames":[{"Colors":[{"R":0,"G":1,"B":0,"A":1}],"PointsCounts":[{"PointsCount":1}],
                 "Steps":[{"Points":[{"X":1,"Y":2}]}]}]},
              {"SilkID":1,"Enable":true,"StepsPerFrame":1,"TotalFrames":51,
               "Frames":[{"Colors":[{"R":0,"G":1,"B":0,"A":1}],"PointsCounts":[{"PointsCount":1}],
                 "Steps":[{"Points":[{"X":1,"Y":2}]}]}]},
              {"SilkID":2,"Enable":true,"StepsPerFrame":1,"TotalFrames":51,
               "Frames":[{"Colors":[{"R":0,"G":1,"B":0,"A":1}],"PointsCounts":[{"PointsCount":1}],
                 "Steps":[{"Points":[{"X":1,"Y":2}]}]}]}
            ]}
        """.trimIndent()

        val doc = HandPaintFormat.parse(text)
        assertEquals(171, doc.silks.sumOf { it.totalFrames })
    }
}
