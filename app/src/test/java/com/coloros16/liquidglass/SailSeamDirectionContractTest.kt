package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneTimeline
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 启航交接契约：拖动按手指方向取有向边、内容层按真实可见度绘制、
 * 镜片端点位姿与静止态一致（角度除外，自转在非息屏态冻结）。
 */
class SailSeamDirectionContractTest {

    private val text =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()

    private fun body(fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(from, i + 1)
                }
            }
            i++
        }
        error("$fn 括号不闭合")
    }

    /** 反向拖动取反向边与补进度；正向取推进边与正进度。 */
    @Test
    fun reverseScrubPicksReverseEdgeAndComplement() {
        assertEquals(TransitionEdge.LOCK_TO_AOD, SceneTimeline.scrubEdgeAt(0.3f, true))
        assertEquals(0.4f, SceneTimeline.scrubLocalT(0.3f, true), 1e-6f)
        assertEquals(TransitionEdge.AOD_TO_LOCK, SceneTimeline.scrubEdgeAt(0.3f, false))
        assertEquals(0.6f, SceneTimeline.scrubLocalT(0.3f, false), 1e-6f)
        assertEquals(TransitionEdge.HOME_TO_LOCK, SceneTimeline.scrubEdgeAt(0.8f, true))
        assertEquals(0.4f, SceneTimeline.scrubLocalT(0.8f, true), 1e-6f)
        assertEquals(TransitionEdge.LOCK_TO_HOME, SceneTimeline.scrubEdgeAt(0.8f, false))
        assertEquals(0.6f, SceneTimeline.scrubLocalT(0.8f, false), 1e-6f)
    }

    /** 启航拖动必须走方向式取值，按位置取样会把另一条边倒放。 */
    @Test
    fun sailSceneSamplesDirectedEdge() {
        val b = body("drawSailScene")
        assertTrue("拖动取有向边", b.contains("if (scrubP >= 0f) scrubEdge else edge"))
        assertTrue("拖动取补进度", b.contains("if (scrubP >= 0f) scrubT else t"))
        assertFalse("不得按位置取样镜片", b.contains("sampleTimeline(scrubP"))
        assertTrue("拖动按位置线性", b.contains("direct = scrubP >= 0f, spinDeg = lensTransitionAngle"))
    }

    /**
     * 内容层可见度由层内元素承担（`drawLockWeather/Card`、`homeStaggerPose` 各自淡入），
     * 外层再压整层 alpha 会与元素级淡出相乘，内容在滑出窗口前就淡没。
     */
    @Test
    fun contentLayersLeaveVisibilityToElements() {
        val b = body("drawSailScene")
        assertTrue("锁屏层整层不透明", b.contains("drawLockOverlay(canvas, w, h, 1f)"))
        assertTrue("图标层整层不透明", b.contains("drawSceneHomeIcons(canvas, w, h, 1f)"))
        assertTrue("托盘层整层不透明", b.contains("drawSceneHomeDock(canvas, w, h, 1f)"))
        val seg = b.substring(b.indexOf("val lockAlpha"), b.indexOf("drawSceneClock"))
        assertFalse("有窗口的层不得再 saveLayerAlpha", seg.contains("canvas.saveLayerAlpha"))
    }

    /** 所有吃 effEdge 的交接件都走方向式；只有 beginScrub 允许按位置给默认边。 */
    @Test
    fun onlyBeginScrubUsesPositionalEdge() {
        val hits = Regex("""SceneTimeline\.(edgeAt|localT)\(scrubP\)""").findAll(text).toList()
        assertEquals("beginScrub 只允许初始化进度", 1, hits.size)
        val begin = body("beginScrub")
        assertTrue(begin.contains("scrubEdge = null"))
        assertTrue(begin.contains("SceneTimeline.localT(scrubP)"))
    }

    /** 镜片端点必须落在静止态位姿上，切分支时不得重设姿态。 */
    @Test
    fun sailEndpointsMatchStaticPoses() {
        val expanded = SailLensMotion.expandedScale(2.17f)
        val sampled = SailLensMotion.Pose()
        val still = SailLensMotion.Pose()
        for (edge in TransitionEdge.values()) {
            for ((t, state) in listOf(0f to edge.from, 1f to edge.to)) {
                SailLensMotion.sample(edge, t, 0.5f, 0.435f, expanded, sampled)
                SailLensMotion.sampleStatic(state, 0.5f, 0.435f, expanded, still)
                assertEquals("$edge t=$t scale", still.scale, sampled.scale, 1e-4f)
                assertEquals("$edge t=$t distortion", still.distortion, sampled.distortion, 1e-4f)
                // 桌面静止 blur=16 服务整屏轻模糊轨；镜片在该态不绘制，端点值无观感
                if (state != SceneState.HOME) {
                    assertEquals("$edge t=$t blur", still.blur, sampled.blur, 1e-4f)
                }
                assertEquals("$edge t=$t decorAlpha", still.decorAlpha, sampled.decorAlpha, 1e-4f)
                assertEquals("$edge t=$t centerX", still.centerX, sampled.centerX, 1e-4f)
                assertEquals("$edge t=$t centerY", still.centerY, sampled.centerY, 1e-4f)
                assertEquals("$edge t=$t decorAngle", still.decorAngleDeg, sampled.decorAngleDeg, 1e-4f)
                assertEquals("$edge t=$t ripple", still.ripple, sampled.ripple, 1e-4f)
            }
        }
    }
}
