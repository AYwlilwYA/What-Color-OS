package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 转场期两层时钟各用自己的编辑布局与锚点。
 *
 * 修前两层都按当前态取布局、锚点与默认位 ⇒ 落位瞬间时钟从源态位置跳到目标态位置，
 * 用户拖过的偏移也只在当前态那一层生效。
 */
class AodClockLayerHandoverContractTest {

    private fun delegate(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewEditDelegate.kt",
    ).readText()

    private fun preview(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until text.length) {
            val c = text[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    /** 绘制入口必须显式收「这一层是哪个静止态」，默认取当前态保编辑覆盖层不变。 */
    @Test
    fun drawClockOverrideTakesExplicitSurfaceState() {
        val fn = body(delegate(), "drawClockOverride")
        assertTrue("有显式态参数", fn.contains("surfaceState: SceneState = state,"))
        assertTrue("门控看显式态", fn.contains("if (surfaceState != SceneState.AOD && surfaceState != SceneState.LOCK) return false"))
        assertTrue("布局取显式态", fn.contains("val s = settingsOf(surfaceState) ?: return false"))
        assertFalse("不得再读当前态布局", fn.contains("val s = settings ?: return false"))
    }

    /** 中心点解析（锚点 + 默认位）也必须按显式态取。 */
    @Test
    fun centerResolverKeysOffExplicitState() {
        val fn = body(delegate(), "clockCenterPx")
        assertTrue("收显式态", fn.contains("surfaceState: SceneState = state,"))
        assertTrue("锚点按显式态", fn.contains("anchorOf?.invoke(surfaceState)"))
        assertTrue("默认位按显式态", fn.contains("val surf = surfaceOf(surfaceState)"))
        assertFalse("不得读当前态锚点", fn.contains("anchorOf?.invoke(state)"))
        assertFalse("不得读当前态默认位", fn.contains("overlay.defaultYOf(surface)"))
    }

    /** 一层一套布局：绘制链把显式态一路传到中心点解析。 */
    @Test
    fun drawClockThreadsSurfaceState() {
        val fn = body(delegate(), "drawClock")
        assertTrue("收显式态", fn.contains("surfaceState: SceneState = state,"))
        assertTrue("传给中心点", fn.contains("clockCenterPx(s, w, h, surfaceState)"))
    }

    /** 布局映射只有一处，静态与转场同源。 */
    @Test
    fun singleLayoutResolverForBothPaths() {
        val src = delegate()
        assertTrue("解析器按态取", src.contains("private fun settingsOf(s: SceneState): LockLayoutSettings? = when (s) {"))
        val prop = src.substringAfter("private val settings: LockLayoutSettings?").substringBefore("private fun settingsOf")
        assertTrue("当前态复用解析器", prop.contains("get() = settingsOf(state)"))
        assertTrue("转场态复用解析器", body(src, "drawClockOverride").contains("settingsOf(surfaceState)"))
        assertTrue("息屏取息屏布局", src.contains("SceneState.AOD -> aodSettings"))
        assertTrue("锁屏取锁屏布局", src.contains("SceneState.LOCK -> lockSettings"))
    }

    /** 非场景转场里，息屏层与锁屏层各传自己的态。 */
    @Test
    fun aodAndLockLayersPassTheirOwnState() {
        val src = preview()
        assertTrue(
            "息屏层传息屏",
            body(src, "drawAod").contains("surfaceState = SceneState.AOD"),
        )
        assertTrue(
            "锁屏层传锁屏",
            body(src, "drawLock").contains("surfaceState = SceneState.LOCK"),
        )
    }

    /** 静止路径不传，沿用当前态（编辑覆盖层与静态帧同一份布局）。 */
    @Test
    fun staticPathKeepsAmbientDefault() {
        val fn = body(preview(), "drawSceneClock")
        assertTrue(
            "静止路径按当前态画",
            Regex("drawClockOverride\\(\\s*canvas, w, h, timeText, dateText, sceneClockColor\\(\\),")
                .containsMatchIn(fn),
        )
        assertFalse("静止路径不传显式态", fn.contains("surfaceState ="))
    }

    /** 场景路径本来就是两层各取自己的布局，非场景修后与它同口径。 */
    @Test
    fun scenePathAlreadyResolvedPerLayer() {
        val fn = body(delegate(), "drawSceneClockAt")
        assertTrue("源层布局", fn.contains("val fromSettings = layoutOf(fromState) ?: base"))
        assertTrue("目标层布局", fn.contains("val toSettings = layoutOf(toState) ?: base"))
        assertTrue("按进度插值", fn.contains("lerp(fromSettings.clockScale, toSettings.clockScale, e)"))
    }

    /** 阳性对照：修前两层共用当前态布局，默认位相差 0.28 屏高。 */
    @Test
    fun positiveControlOldSharedLayoutJumpedByDefaultGap() {
        val src = delegate()
        assertTrue("息屏默认位 0.435", src.contains("const val AOD_DEFAULT_Y = 0.435f"))
        assertTrue("锁屏默认位 0.155", src.contains("const val LOCK_DEFAULT_Y = 0.155f"))
        val gap = 0.435f - 0.155f
        assertEquals("默认位差 0.28 屏高", 0.28f, gap, 1e-6f)
        assertEquals("2376 高屏上跳 665px", 665.28f, gap * 2376f, 0.01f)
    }

    /** 用户拖过的偏移也要各层各生效：解析走各自布局。 */
    @Test
    fun editedOffsetFollowsOwnLayout() {
        val fn = body(delegate(), "clockCenterPx")
        assertTrue("横轴取本层配置", fn.contains("ClockLayout.configToVisual(s.clockX, ax, overlay.defaultX()) * w"))
        assertTrue("纵轴取本层配置", fn.contains("ClockLayout.configToVisual(s.clockY, ay, overlay.defaultYOf(surf)) * h"))
        assertTrue("两轴都算偏移", fn.contains(") * w to"))
    }

    /** 新增绘制链不得轮询。 */
    @Test
    fun clockHandoverHasNoPolling() {
        for (name in listOf("drawClockOverride", "drawClock", "clockCenterPx", "settingsOf")) {
            val fn = body(delegate(), name)
            assertFalse("$name 不得 sleep", fn.contains("Thread.sleep"))
            assertFalse("$name 不得自调度", fn.contains("postDelayed"))
        }
    }
}
