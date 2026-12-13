package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 换卡过渡契约：横滑/点副岛/点堆叠三路都触发过渡，旧卡淡出且不抢命中区。 */
class SeedlingCardSwitchContractTest {

    private val src: String by lazy {
        File("src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt")
            .readText()
            .replace("\r\n", "\n")
    }

    @Test
    fun hasSwitchDurationConstant() {
        assertTrue(src.contains("private const val CARD_SWITCH_MS = 220L"))
    }

    @Test
    fun beginSwitchRecordsFromAndDirection() {
        assertTrue(src.contains("fun beginCardSwitch(from: SeedlingActivity, dir: Int)"))
        assertTrue(src.contains("cardSwitchFrom = from"))
        assertTrue(src.contains("cardSwitchStartMs = SystemClock.uptimeMillis()"))
        assertTrue(src.contains("cardSwitchDir = if (dir >= 0) 1 else -1"))
    }

    @Test
    fun drawBlendsOutgoingAndIncoming() {
        assertTrue("旧卡淡出", src.contains("1f - ease, recordHits = false"))
        assertTrue("新卡淡入", src.contains("w.toFloat(), h.toFloat(), ease)"))
        assertTrue("按方向横移", src.contains("18f * d * (1f - ease) * cardSwitchDir"))
    }

    @Test
    fun outgoingCardDoesNotOwnHits() {
        assertTrue(src.contains("val keep = if (recordHits) -1 else actionRects.size"))
        assertTrue(src.contains("while (actionRects.size > keep) actionRects.removeAt(actionRects.size - 1)"))
    }

    @Test
    fun threeEntryPointsBeginSwitch() {
        assertTrue("横滑换卡", src.contains("islandView?.beginCardSwitch(prevAct, dir)"))
        assertTrue("点副岛按相对位置定向", src.contains("islandView?.beginCardSwitch(previous, if (nextIndex >= prevIndex) 1 else -1)"))
        assertTrue("点堆叠卡", src.contains("islandView?.beginCardSwitch(prevAct, 1)"))
    }
}
