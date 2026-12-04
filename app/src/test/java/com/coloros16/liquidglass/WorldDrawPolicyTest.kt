package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.WorldDrawPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 世界层绘制门：锁屏面静止期不得画世界层，否则挂在窗口根上会盖住锁屏内容。
 *
 * 息屏根里只有我们的层，静止期必须照画 —— 所以门不能只认 `active`。
 */
class WorldDrawPolicyTest {

    @Test
    fun aodSurfaceDrawsEvenWhenIdle() {
        assertTrue("息屏面静止期必须画世界层", WorldDrawPolicy.allowWorld(active = false, surface = SceneState.AOD))
    }

    @Test
    fun lockSurfaceDrawsOnlyWhileActive() {
        assertTrue("锁屏面转场期要画", WorldDrawPolicy.allowWorld(active = true, surface = SceneState.LOCK))
        assertFalse("锁屏面静止期不许画（会盖住锁屏）", WorldDrawPolicy.allowWorld(active = false, surface = SceneState.LOCK))
    }

    @Test
    fun wholeLayerFollowsSameGate() {
        assertTrue("息屏面静止期整层照画", WorldDrawPolicy.allowPaint(active = false, surface = SceneState.AOD))
        assertTrue("锁屏面转场期整层照画", WorldDrawPolicy.allowPaint(active = true, surface = SceneState.LOCK))
        assertFalse("锁屏面静止期一个像素都不许出", WorldDrawPolicy.allowPaint(active = false, surface = SceneState.LOCK))
        assertFalse("桌面面静止期一个像素都不许出", WorldDrawPolicy.allowPaint(active = false, surface = SceneState.HOME))
    }

    @Test
    fun lastFrameIsDeliveredWhileActive() {
        val hook = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue("正常帧路径必须 active=true（含 t=1.000 末帧），否则落位那一帧会消失",
            hook.contains("layer.bind(params, sceneLayers, playing = true)"))
    }

    @Test
    fun noLayerTickClearsEverything() {
        val layer = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt").readText()
        val fn = layer.substringAfter("fun bind(").substringBefore("fun bindEffect(")
        assertTrue("无参无层必须整层撤掉",
            fn.contains("source == null && sceneLayers == null") && fn.contains("release()"))
        assertTrue(
            "撤层必须发生在写 params 之前，否则只清 params、压暗/效果/世界层照样留着",
            fn.indexOf("release()") < fn.indexOf("params = source"),
        )
    }

    @Test
    fun layerUsesSurfaceAwareGate() {
        val layer = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt").readText()
        val fn = layer.substringAfter("override fun onDraw(").substringBefore("private fun drawWorld(")
        val gateAt = fn.indexOf("WorldDrawPolicy.allowPaint(active, surface)")
        assertTrue("整层绘制必须过 WorldDrawPolicy.allowPaint", gateAt >= 0)
        val draws = listOf(
            "drawWorld(canvas, w, h)",
            "drawEffect(canvas, w, h)",
            "drawRevealDim(",
            "drawDim(canvas",
        )
        for (d in draws) assertTrue("$d 必须在门之后", fn.indexOf(d) > gateAt)
        assertTrue(
            "门关必须提前返回，不能继续落到效果层/遮罩/压暗",
            Regex("allowPaint\\(active, surface\\)\\)\\s*\\{[\\s\\S]*?return").containsMatchIn(fn),
        )
        assertTrue("门关分支要写回状态，否则日志会停在 true（看不到「关掉」）",
            fn.contains("worldDrawn = false") && fn.contains("world gated off"))
    }
}
