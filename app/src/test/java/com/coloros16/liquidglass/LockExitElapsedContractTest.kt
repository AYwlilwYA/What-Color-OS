package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SystemSceneMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 内容退场按绝对 elapsed（AOD-174）：引擎纯函数数值 + 预览/控制端消费点契约。
 *
 * 播放器可能把整条边压得比样式时长快数倍，按 t 查表会把 200ms 退场缩成几十毫秒，
 * 并在泵首写的一帧里跨过多个 t 值形成台阶；墙钟 elapsed 与整条边时长无关。
 */
class LockExitElapsedContractTest {

    // ---- 引擎纯函数 ----

    @Test
    fun easedStartsAtZeroAndEndsAtOne() {
        assertEquals(0f, SystemSceneMotion.lockExitEased(0L), 1e-6f)
        assertEquals(1f, SystemSceneMotion.lockExitEased(200L), 1e-6f)
        assertEquals(1f, SystemSceneMotion.lockExitEased(300L), 1e-6f)
        assertEquals(1f, SystemSceneMotion.lockExitEased(10_000L), 1e-6f)
    }

    @Test
    fun easedAtHalfTimeIsSymmetricHalf() {
        // MASK = cubic-bezier(0.33, 0, 0.67, 1)，控制点对称 ⇒ 半程约 0.5
        assertEquals(0.5f, SystemSceneMotion.lockExitEased(100L), 0.03f)
    }

    @Test
    fun easedIsMonotonic() {
        var last = -1f
        var ms = 0L
        while (ms <= 300L) {
            val v = SystemSceneMotion.lockExitEased(ms)
            assertTrue("elapsed=$ms 时进度回退：$last -> $v", v >= last)
            last = v
            ms += 10L
        }
    }

    @Test
    fun scaleInterpolatesBothEndsLinearly() {
        assertEquals(1.1f, SystemSceneMotion.lockExitScale(1.1f, 0.95f, 0f), 1e-6f)
        assertEquals(0.95f, SystemSceneMotion.lockExitScale(1.1f, 0.95f, 1f), 1e-6f)
        assertEquals(1.025f, SystemSceneMotion.lockExitScale(1.1f, 0.95f, 0.5f), 1e-6f)
        assertEquals(0.98f, SystemSceneMotion.lockExitScale(1f, SystemSceneMotion.HOME_SCALE_IN, 0.5f), 1e-6f)
    }

    // ---- 预览消费点 ----

    private fun previewSrc(): String = File(
        "../app/src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    private fun exitFn(): String {
        val src = previewSrc()
        return src.substringAfter("private fun applyLockExitElapsed()").substringBefore("\n    }")
    }

    @Test
    fun previewCoversOnlyLockHomeEdges() {
        val fn = exitFn()
        assertTrue("必须只覆盖两条边：$fn", fn.contains("LOCK_TO_HOME") && fn.contains("HOME_TO_LOCK"))
        assertTrue("退出条件必须含边过滤", fn.contains("return"))
    }

    /** HOME_TO_LOCK 退场的是桌面内容，覆盖 lockAlpha 会把锁屏进场打平。 */
    @Test
    fun homeToLockCoversHomeSideNotLockSide() {
        val fn = exitFn()
        val home = fn.substringAfter("} else {")
        assertTrue("HOME_TO_LOCK 必须覆盖 homeAlpha：$home", home.contains("layers.homeAlpha = 1f - eased"))
        assertTrue("HOME_TO_LOCK 必须覆盖 homeScale：$home", home.contains("layers.homeScale ="))
        assertTrue("HOME_TO_LOCK 不得覆盖 lockAlpha", !home.contains("layers.lockAlpha"))
        val lock = fn.substringAfter("if (e == TransitionEdge.LOCK_TO_HOME)").substringBefore("} else {")
        assertTrue("LOCK_TO_HOME 必须覆盖 lockAlpha：$lock", lock.contains("layers.lockAlpha = 1f - eased"))
        assertTrue("LOCK_TO_HOME 必须覆盖 lockScale", lock.contains("layers.lockScale ="))
    }

    @Test
    fun previewSkipsScrubAndUnknownStart() {
        val fn = exitFn()
        assertTrue("拖动不走 elapsed", fn.contains("scrubP >= 0f"))
        assertTrue("起点未知退回 t 口径", fn.contains("playbackStartMs <= 0L"))
    }

    @Test
    fun previewKeepsMonotonicWithinEdge() {
        val fn = exitFn()
        assertTrue("同边内不回涨", fn.contains("eased < lockExitLastEased"))
        assertTrue("新一次播放重置单调基准", fn.contains("lockExitGeneration != playbackStartMs"))
    }

    @Test
    fun previewRecomputesAfterSample() {
        val src = previewSrc()
        val fn = src.substringAfter("private fun sampleLayers()").substringBefore("\n    /**")
        val sampleAt = fn.indexOf("SystemSceneMotion.sample(")
        val coverAt = fn.indexOf("applyLockExitElapsed()")
        assertTrue("覆盖必须在 sample 之后", sampleAt >= 0 && coverAt > sampleAt)
    }

    // ---- 控制端起点 ----

    @Test
    fun controllerStampsStartOnPlayAndClearsOnLeave() {
        val src = File(
            "../app/src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt",
        ).readText()
        val play = src.substringAfter("private fun startPlayback(").substringBefore("\n    }")
        assertTrue("起播必须盖起点", play.contains("preview.playbackStartMs = SystemClock.uptimeMillis()"))
        val clears = Regex("preview\\.playbackStartMs = 0L").findAll(src).count()
        assertTrue("离开播放/拖动时必须清起点，实有 $clears 处", clears >= 2)
        val scrubStart = src.substringAfter("override fun onScrubStart()").substringBefore("private fun renderScrubPosition(")
        assertTrue("打断播放改拖动时必须清起点（否则墙钟覆盖压掉手指进度）",
            scrubStart.contains("preview.playbackStartMs = 0L"))
    }
}
