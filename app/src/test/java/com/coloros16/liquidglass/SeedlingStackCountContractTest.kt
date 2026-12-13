package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingLayoutParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 展开态堆叠提示计数契约：堆叠只由「排队活动」驱动，主卡与左右副岛不计入，
 * 否则 1 主卡 + 1 副岛会在背后多画一层堆叠提示。
 */
class SeedlingStackCountContractTest {

    private val p = SeedlingLayoutParams()

    /** 窗口侧传的是 1 + 排队数。 */
    private fun layersForActivities(totalActivities: Int): Int {
        val satellites = minOf(totalActivities - 1, 2)
        val queued = (totalActivities - 1 - satellites).coerceAtLeast(0)
        return p.stackLayerCount(1 + queued)
    }

    @Test
    fun singleActivityHasNoStack() {
        assertEquals(0, layersForActivities(1))
    }

    @Test
    fun mainPlusSatelliteHasNoStack() {
        assertEquals("1 主卡 + 1 副岛不许堆叠", 0, layersForActivities(2))
        assertEquals("1 主卡 + 2 副岛不许堆叠", 0, layersForActivities(3))
    }

    @Test
    fun queuedBeyondSatellitesDrivesStack() {
        assertEquals(1, layersForActivities(4))
        assertEquals(2, layersForActivities(5))
        assertEquals("上限 2 层", 2, layersForActivities(9))
    }

    @Test
    fun windowUsesQueuedCountNotTotal() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt").readText()
        assertTrue("堆叠层须按排队数计", src.contains("params.stackLayerCount(1 + stackQueuedCount)"))
        assertTrue("须记录排队数", src.contains("stackQueuedCount = layout.queued.size"))
    }
}
