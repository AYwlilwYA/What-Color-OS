package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SeedlingCardReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 多卡逐卡入场契约：每张卡有独立进度、按序错峰、末位可达。 */
class SeedlingCardRevealContractTest {

    @Test
    fun firstCardLeadsOthers() {
        val m = 0.55f
        val p0 = SeedlingCardReveal.progress(m, 0)
        val p1 = SeedlingCardReveal.progress(m, 1)
        val p2 = SeedlingCardReveal.progress(m, 2)
        assertTrue("首卡进度须高于后续卡", p0 > p1)
        assertTrue("第二卡高于第三卡", p1 > p2)
    }

    @Test
    fun notAllTogether() {
        // 同一 morph 下不同卡进度必须不同，否则就是「连一起」
        val m = 0.55f
        assertTrue(SeedlingCardReveal.progress(m, 0) != SeedlingCardReveal.progress(m, 1))
    }

    @Test
    fun zeroAtStartAndOneAtEnd() {
        assertEquals(0f, SeedlingCardReveal.progress(0f, 0), 0f)
        assertEquals(1f, SeedlingCardReveal.progress(1f, 0), 0f)
        assertEquals(1f, SeedlingCardReveal.progress(1f, 2), 0f)
    }

    @Test
    fun lastCardReachable() {
        assertTrue("末位卡在收盘时必须落位", SeedlingCardReveal.progress(1f, 9) >= 1f - 1e-4f)
        assertTrue("末位卡起点有上限", SeedlingCardReveal.progress(0.46f, 9) > 0f)
    }

    @Test
    fun slideOffsetDecaysToZero() {
        assertEquals(20f, SeedlingCardReveal.slideOffsetPx(0f, 20f), 0f)
        assertEquals(0f, SeedlingCardReveal.slideOffsetPx(1f, 20f), 0f)
        assertEquals(10f, SeedlingCardReveal.slideOffsetPx(0.5f, 20f), 1e-4f)
    }

    @Test
    fun windowUsesPerCardReveal() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt").readText()
        assertTrue("OP 副卡须逐卡进度", src.contains("SeedlingCardReveal.progress(morphU, idx)"))
    }
}
