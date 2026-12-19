package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * sfc-miss 诊断节流契约。
 *
 * 真实现象：流体云小岛可见期区域抓屏以 30FPS 跑，C15 上 shade sfc 恒解析不到
 * （getSurfaceControl() 返回 invalid）→ 原「失败重试循环每轮必打」的 sfc-miss
 * 每秒 30~60 条，把 logcat 冲爆并干扰其它线取证。
 *
 * 钉的是意图：状态不变时节流、状态变化立即打（根因可见性不丢）。
 */
class SfcMissDiagThrottleContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText().replace("\r\n", "\n")

    private fun helperBlock(src: String): String {
        val fn = src.indexOf("private fun diagSfcMiss(")
        assertTrue("diagSfcMiss 节流函数必须在", fn >= 0)
        return src.substring(fn, minOf(src.length, fn + 900))
    }

    @Test
    fun missGoesThroughThrottleHelper() {
        val src = hook()
        assertEquals(
            "sfc-miss 只允许在 diagSfcMiss 内打印一处",
            1,
            Regex("\"sfc-miss\"").findAll(src).count(),
        )
        assertTrue("resolveShadeSfcOrFallback 必须改走 diagSfcMiss", src.contains("diagSfcMiss(\n            sfcState,"))
    }

    @Test
    fun stateChangeLogsImmediately() {
        val block = helperBlock(hook())
        assertTrue("必须带状态指纹入参", block.contains("state: String"))
        assertTrue("状态变化必须立即打印（不节流）", block.contains("state == sfcMissLastState"))
        assertTrue("状态指纹必须落盘以便比对", block.contains("sfcMissLastState = state"))
    }

    @Test
    fun stableStateIsThrottled() {
        val block = helperBlock(hook())
        assertTrue("必须按最小间隔节流", block.contains("SFC_MISS_LOG_MIN_INTERVAL_MS"))
        assertTrue("节流窗口内只累加计数不打印", block.contains("sfcMissSuppressed++"))
        assertTrue("打印时附带被吞条数", block.contains("suppressed="))
        assertTrue("打印后清零计数", block.contains("sfcMissSuppressed = 0"))
    }
}
