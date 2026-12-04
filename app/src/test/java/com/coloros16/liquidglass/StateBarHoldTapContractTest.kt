package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 长按不动的抬手必须落成点击。
 *
 * 治过的问题：按压超过长按阈值（320ms）就进入拖动，抬手只把进度回落到原位，
 * 状态没切 ⇒ 用户看到的是「点了没反应」。这是真机偶发无响应的一次来源。
 */
class StateBarHoldTapContractTest {

    private val src =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodStateBar.kt").readText()

    private fun bodyOf(name: String): String {
        val at = src.indexOf("override fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until src.length) {
            val c = src[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    @Test
    fun holdPressMarksTapFallback() {
        val longPress = src.substring(src.indexOf("private val longPress"), src.indexOf("init {"))
        assertTrue("长按必须记下这次拖动可能只是长按", longPress.contains("holdScrub = true"))
    }

    @Test
    fun dragClearsTapFallback() {
        val touch = bodyOf("onTouchEvent")
        assertTrue("越过 slop 就必须取消长按点击回退", touch.contains("abs(x - downX) > touchSlop) holdScrub = false"))
    }

    @Test
    fun releaseAfterHoldStillTaps() {
        val touch = bodyOf("onTouchEvent")
        val start = touch.indexOf("val tapped = holdScrub")
        assertTrue("抬手必须识别长按未移动", start >= 0)
        val tail = touch.substring(start)
        val endAt = tail.indexOf("listener?.onScrubEnd")
        val tapAt = tail.indexOf("listener?.onTap(indexAt(x))")
        assertTrue("先收拖尾", endAt >= 0)
        assertTrue("长按未移动后必须补点击", tapAt > endAt)
    }

    @Test
    fun cancelClearsTapFallback() {
        val touch = bodyOf("onTouchEvent")
        val cancelAt = touch.indexOf("ACTION_CANCEL")
        assertTrue(cancelAt >= 0)
        assertTrue("取消手势要清掉长按标记", touch.substring(cancelAt).contains("holdScrub = false"))
    }
}
