package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 预览侧照片八通道契约：与 hook 的 `world-photo-ch` 同槽位、同格式化，供逐帧比对。
 *
 * 治过的病：预览只有通用的 `preview-frame`（层量），照片八条通道在预览侧无从取证，
 * 而 AOD→HOME 这类边在 hook 侧被息屏根撤层挡住，只能在预览里逐帧核对。
 */
class PreviewPhotoFrameChannelContractTest {

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    private fun world(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt",
    ).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        var i = at
        while (i < text.length) {
            val c = text[i]
            if (c == '{') {
                depth++
                started = true
            } else if (c == '}') {
                depth--
                if (started && depth == 0) break
            }
            if (started) sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun logBody(): String = body(preview(), "logPhotoFrame")

    @Test
    fun logsAllEightSlotsInSlotOrder() {
        val b = logBody()
        assertTrue("必须找到 logPhotoFrame", b.isNotEmpty())
        val idx = (0..7).map { b.indexOf("v[$it]") }
        assertTrue("八个槽位都必须出现：$idx", idx.all { it >= 0 })
        assertTrue("槽位顺序必须与 PhotoStyle.SLOT_* 一致：$idx", idx == idx.sorted())
        assertFalse("越界槽位 v[8] 不许出现", b.contains("v[8]"))
    }

    @Test
    fun lastSlotUsesThreeDecimalsOthersTwo() {
        val b = logBody()
        assertTrue("照片透明度要三位小数", b.contains("\"%.3f\".format(v[7])"))
        assertTrue("其余通道两位小数", b.contains("\"%.2f\".format(v[6])"))
        assertFalse("透明度不能用两位小数（会吞掉小步变化）", b.contains("\"%.2f\".format(v[7])"))
    }

    @Test
    fun sampledBeforeLoggedSameFrame() {
        val scene = body(preview(), "drawPhotoScene")
        // 落位补端点那条在静止分支（该分支没有 sample 调用），所以钉「边内当帧」这一对
        val sampleAt = scene.indexOf("PhotoStyleMotion.sample(photo, effEdge")
        val logAt = scene.lastIndexOf("logPhotoFrame(")
        assertTrue("drawPhotoScene 必须采样边内值", sampleAt >= 0)
        assertTrue("当帧日志必须紧跟采样之后（取同一帧的值）：sample=$sampleAt log=$logAt", logAt > sampleAt)
        assertEquals(
            "只允许两处调用：落位补端点 + 当帧",
            2,
            Regex("logPhotoFrame\\(").findAll(scene).count(),
        )
    }

    @Test
    fun endpointAllowedOncePerEdgeCycle() {
        val b = logBody()
        assertTrue("端点必须只放行一次", b.contains("if (photoFrameDoneEdge == edge) return"))
        assertTrue("进边时必须复位，否则后续循环拿不到端点帧", b.contains("photoFrameDoneEdge = null"))
        assertTrue("端点判定用 t>=0.999", b.contains("t < 0.999f"))
    }

    @Test
    fun inEdgeLoggedAtKeyedThrottle() {
        val b = logBody()
        assertTrue("边内必须按 120ms 节流", b.contains("now - photoFrameAt < PREVIEW_FRAME_IN_EDGE_MS"))
        assertTrue("节流必须按边分账", b.contains("photoFrameAtEdge == edge"))
    }

    @Test
    fun staticAndShortArraysAreSkipped() {
        val b = logBody()
        assertTrue("静止态与短数组必须早退", b.contains("if (edge == null || v.size < 8) return"))
        assertTrue("诊断必须标出播放/拖动", b.contains("mode=\$mode"))
    }

    @Test
    fun channelNameDistinctFromHook() {
        assertTrue("预览通道名固定为 photo-frame", logBody().contains("\"photo-frame: mode=\$mode \$msg\""))
        // 只钉「日志字面量」，不钉文档里提到 hook 通道名（注释里说明同源是允许的）
        assertFalse("预览不许打 hook 的通道名", preview().contains("\"world-photo-ch: "))
        assertTrue("hook 侧通道仍在", world().contains("\"world-photo-ch: "))
    }

    @Test
    fun bothSidesShareSlotFormat() {
        val w = body(world(), "logPhotoFrame")
        assertTrue("hook 侧必须有八槽格式化", w.isNotEmpty() && w.contains("\"%.3f\".format(v[7])"))
        val p = logBody()
        for (slot in 0..7) {
            assertTrue("两侧必须都取 v[$slot]", w.contains("v[$slot]") && p.contains("v[$slot]"))
        }
    }

    @Test
    fun settlesWithEndpointFrameWhenEdgeEndsWithoutT1() {
        val scene = body(preview(), "drawPhotoScene")
        assertTrue("进边时要记住本次边", scene.contains("photoFrameLastEdge = effEdge"))
        assertTrue("落位首帧要补一条端点帧", scene.contains("logPhotoFrame(last, 1f, photo.id"))
        assertTrue("只在真到目标态的播放路径补（拖动/被打断不补）", scene.contains("scrubP < 0f && scene == last.to"))
    }

    @Test
    fun logPathHasNoPolling() {
        val b = logBody()
        assertFalse("诊断路径不许起轮询", b.contains("while (") || b.contains("postDelayed") || b.contains("Timer"))
    }
}
