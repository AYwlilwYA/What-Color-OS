package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HomeIconEntrancePreviewContractTest {
    private val preview = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()

    @Test fun bothPreviewPathsUseTheGridMotion() {
        assertTrue(Regex("drawAppGrid\\(canvas, geo, iconEntranceElapsedMs\\(\\)").findAll(preview).count() >= 2)
        val grid = preview.substringAfter("private fun drawAppGrid(").substringBefore("private fun iconEntranceElapsedMs")
        val loop = grid.indexOf("for (index")
        assertTrue(grid.indexOf("HomeMotion.iconEntrance(") in 0 until loop)
        assertTrue(grid.indexOf("canvas.rotate(iconPose.rotationDeg, w / 2f, h / 2f)") in 0 until loop)
        assertTrue(grid.indexOf("canvas.scale(iconPose.scale, iconPose.scale, w / 2f, h / 2f)") in 0 until loop)
    }

    @Test fun exitsRunBackAlongTheSamePose() {
        val fn = preview.substringAfter("private fun iconEntranceElapsedMs(").substringBefore("private fun iconDurationMs")
        assertTrue(fn.contains("effEdge.to == SceneState.HOME"))
        assertTrue(fn.contains("effEdge.from != SceneState.HOME"))
        assertTrue(fn.contains("if (entering) elapsed else duration - elapsed"))
    }
}
