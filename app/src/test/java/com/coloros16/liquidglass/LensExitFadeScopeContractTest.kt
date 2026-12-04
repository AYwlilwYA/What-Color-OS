package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 退出息屏整幅淡出契约：底图与压暗必须和镜片吃同一个 alpha，否则撤层那一帧整屏亮度硬切。
 */
class LensExitFadeScopeContractTest {

    private val world = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt",
    ).readText()

    private val layer = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
    ).readText()

    private val state = File(
        "src/main/kotlin/com/coloros16/liquidglass/engine/ExitFadeState.kt",
    ).readText()

    private fun drawLens(): String {
        val at = world.indexOf("fun drawLens(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until world.length) {
            val c = world[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    /** 只有两条退出息屏边整幅淡出。 */
    @Test
    fun exitEdgesAreTheTwoAodToOthers() {
        val b = drawLens()
        assertTrue(
            "整幅淡出只作用于退出息屏两边",
            b.contains(
                "val fadeWhole = edge == TransitionEdge.AOD_TO_LOCK || " +
                    "edge == TransitionEdge.AOD_TO_HOME",
            ),
        )
    }

    /** ★核心：整幅 alpha 层必须在底图之前开、在镜片之后关。 */
    @Test
    fun wholeLayerWrapsBackdropAndDim() {
        val b = drawLens()
        val save = b.indexOf("val whole = if (fadeWhole && shown < 0.999f)")
        val backdrop = b.indexOf("drawBackdrop(canvas, width, height,")
        val lens = b.indexOf("if (lensAlpha > 0.002f)")
        val restore = b.indexOf("canvas.restoreToCount(whole)")
        assertTrue("整幅层必须在", save >= 0)
        assertTrue("底图必须在", backdrop >= 0)
        assertTrue("镜片段必须在", lens >= 0)
        assertTrue("整幅层必须先于底图", save < backdrop)
        assertTrue("镜片段在底图之后", backdrop < lens)
        assertTrue("整幅层必须在镜片之后关", restore > lens)
    }

    /** 整幅 alpha 走逐帧追赶，泵跳过窗口时也出中间级。 */
    @Test
    fun wholeAlphaUsesSlew() {
        val b = drawLens()
        assertTrue("整幅 alpha 必须走 slewExitFade", b.contains("slewExitFade(fade, edge, a)"))
        assertTrue("整幅层必须用追赶后的值", b.contains("(shown * 255f).toInt()"))
        assertTrue("slewExitFade 必须调引擎", world.contains("FadeSlew.step(fade.alpha, target, dt)"))
        assertTrue("空闲要复位", world.contains("dt > FADE_SLEW_IDLE_MS"))
        assertTrue("新一圈从满不透明起追", world.contains("fade.alpha = 1f"))
        assertTrue("淡出期必须有逐帧诊断", world.contains("world-exit-fade"))
    }

    /** 非退出边必须清追赶状态，进入息屏才不会带着上一圈的残留值。 */
    @Test
    fun nonFadeEdgesResetSlew() {
        val b = drawLens()
        val elseAt = b.indexOf("} else {\n            fade.reset()")
        assertTrue("非淡出分支必须整体复位", elseAt > 0)
        assertTrue("复位要清时刻", state.contains("atMs = 0L"))
        assertTrue("复位要清收敛计数", state.contains("calm = 0"))
    }

    /** 淡出状态必须按层各持一份：同进程舞台层与覆盖窗口层并存，共用会互相复位。 */
    @Test
    fun fadeStateIsPerLayer() {
        assertTrue(
            "世界层不得再持有跨层共享的追赶字段",
            !world.contains("var fadeSlewAlpha") && !world.contains("var exitFadeActive"),
        )
        assertTrue(
            "转场层必须自持一份状态",
            layer.contains("private val exitFade = ExitFadeState()"),
        )
        assertTrue(
            "世界层必须按调用方传入的状态画",
            drawLens().contains("fade: ExitFadeState"),
        )
    }

    /** 淡出期自续帧：泵不给帧时靠平台帧回调把追赶画完。 */
    @Test
    fun fadeKeepsFramesUntilDone() {
        assertTrue(
            "世界层要暴露淡出进行中标志（收敛且目标静止才停）",
            world.contains(
                "fade.active = fadeWhole && shown > 0.002f && shown < 0.999f && fade.calm < 3",
            ),
        )
        assertTrue(
            "目标还在动就必须续帧（首帧吃上目标不等于淡完了）",
            world.contains("val targetMoved = kotlin.math.abs(a - fade.prevTarget) > 0.001f"),
        )
        assertTrue(
            "收敛计数：目标动了或还差着就归零",
            world.contains(
                "fade.calm = if (targetMoved || kotlin.math.abs(shown - a) > 0.004f) 0 else fade.calm + 1",
            ),
        )
        val clear = layer.indexOf("exitFade.clearFrame()")
        val draw = layer.indexOf("val world = drawWorld(canvas, w, h)")
        assertTrue("每帧先清标志", clear >= 0)
        assertTrue("清标志在绘制之前", clear < draw)
        assertTrue(
            "淡出期必须续帧",
            layer.contains("if (exitFade.active) postInvalidate()"),
        )
    }

    /** 镜片不得被整幅层二次衰减。 */
    @Test
    fun lensNotFadedTwice() {
        assertTrue(
            "整幅淡出时镜片 alpha 取 1，只由外层衰减",
            drawLens().contains("val lensAlpha = if (fadeWhole) 1f else a"),
        )
    }

    /** 阳性对照：只淡镜片（修前写法）底图在层外，索引检查必须抓得到。 */
    @Test
    fun positiveControlLensOnlyLeavesBackdropOutside() {
        val wrong = """
            val a = SailLensMotion.wallpaperVisibility(edge, t, aodAlpha)
            drawBackdrop(canvas, width, height, base, wallpaperScale)
            if (a > 0.002f) {
                val layer = canvas.saveLayerAlpha(0f, 0f, width, height, 255)
                canvas.restoreToCount(layer)
            }
        """.trimIndent()
        assertTrue(
            "阳性对照：底图在 alpha 层之前，正是硬切成因",
            wrong.indexOf("drawBackdrop(") < wrong.indexOf("saveLayerAlpha("),
        )
    }

    /** 淡出窗口占边时长至少两成：600ms 边上约 120ms，够 4~6 个真实帧摊开。 */
    @Test
    fun exitFadeWindowIsWideEnough() {
        assertEquals("淡出起点", 0.80f, SailLensMotion.EXIT_FADE_FROM, 1e-6f)
        assertTrue(
            "窗口宽度不足会把整段淡出压进两三帧",
            1f - SailLensMotion.EXIT_FADE_FROM >= 0.18f,
        )
        val mid = SailLensMotion.wallpaperVisibility(TransitionEdge.AOD_TO_LOCK, 0.9f, 1f)
        assertTrue("t=0.9 必须已经在半透明区间：$mid", mid > 0.15f && mid < 0.85f)
        var prev = 1.001f
        for (i in 0..20) {
            val t = SailLensMotion.EXIT_FADE_FROM + (1f - SailLensMotion.EXIT_FADE_FROM) * i / 20f
            val v = SailLensMotion.wallpaperVisibility(TransitionEdge.AOD_TO_LOCK, t, 1f)
            assertTrue("窗口内必须单调不增：t=$t v=$v", v <= prev + 1e-6f)
            assertTrue("窗口内相邻取样不得成段硬跳：t=$t 落 ${prev - v}", prev - v <= 0.10f)
            prev = v
        }
    }

    /** 淡出窗口之前照片保持满不透明（既有设计口径不变）。 */
    @Test
    fun exitStaysOpaqueBeforeWindow() {
        for (i in 0..8) {
            val t = i / 10f
            assertEquals(
                "t=$t 前段满不透明",
                1f,
                SailLensMotion.wallpaperVisibility(TransitionEdge.AOD_TO_LOCK, t, 1f),
                1e-6f,
            )
            assertEquals(
                "t=$t 前段满不透明",
                1f,
                SailLensMotion.wallpaperVisibility(TransitionEdge.AOD_TO_HOME, t, 1f),
                1e-6f,
            )
        }
        assertEquals(
            0f,
            SailLensMotion.wallpaperVisibility(TransitionEdge.AOD_TO_LOCK, 1f, 1f),
            1e-6f,
        )
    }

    /** 进入息屏从 0 起：底图必须留在整幅层外，否则第一帧露出锁屏。 */
    @Test
    fun enterEdgesKeepOldScope() {
        assertEquals(
            0f,
            SailLensMotion.wallpaperVisibility(TransitionEdge.LOCK_TO_AOD, 0f, 1f),
            1e-6f,
        )
        val line = drawLens().lineSequence().firstOrNull { it.contains("val fadeWhole =") }.orEmpty()
        assertTrue("整幅淡出判定必须在", line.isNotEmpty())
        assertTrue("进入息屏不得整幅淡出", !line.contains("LOCK_TO_AOD"))
        assertTrue("进入息屏不得整幅淡出", !line.contains("HOME_TO_AOD"))
    }
}
