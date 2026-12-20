package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 共享壁纸面隔离：引擎保留原图，锁屏静止面由舞台叠加引擎效果帧。
 *
 * 关键约束：桌面零改动；边内只画一份效果；效果槽变化要能重新落位。
 */
class P0DSharedWallpaperContractTest {

    private val hook = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt",
    ).readText()

    private val layer = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
    ).readText()

    private val stage = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt",
    ).readText()

    private fun body(source: String, marker: String, endMarker: String): String {
        val from = source.indexOf(marker)
        require(from >= 0) { marker }
        val until = source.indexOf(endMarker, from + marker.length)
        require(until > from) { endMarker }
        return source.substring(from, until)
    }

    private val intercept = body(hook, "api.hook(draw)", "Lg.i(TAG, \"mounted:")
    private val applyStatic = body(stage, "private fun applyStatic(", "private fun prewarmOverlayStage(")
    private val applyEffect = body(stage, "private fun applyEffect(", "private fun logEffectInput(")
    private val drawGate = body(layer, "if (!WorldDrawPolicy.allowPaint(", "drawSelfClock(canvas, w, h)")

    @Test
    fun wallpaperHookExposesSharedFaceApi() {
        assertTrue("共享判定", hook.contains("fun sharesWithHome(): Boolean = !lockWallpaperIndependent()"))
        assertTrue("最新帧只读", hook.contains("fun latestFrame(): Bitmap?"))
        assertTrue("帧回调", hook.contains("fun setFrameListener(listener: (() -> Unit)?)"))
        assertTrue("按需出帧", hook.contains("fun requestSharedFrame()"))
        assertTrue("落帧通知", hook.contains("frameListener?.invoke()"))
        assertTrue("热重载清监听", hook.contains("frameListener = null"))
    }

    @Test
    fun sharedModeNeverReplacesEngineBitmap() {
        assertTrue("命中分支判共享", intercept.contains("if (!sharesWithHome())"))
        assertTrue(
            "共享时放行原图",
            intercept.contains("跟随桌面：引擎保留原图") &&
                intercept.contains("return@intercept chain.proceed()"),
        )
        assertTrue("独立模式仍换图", intercept.contains("replaced[0] = cached"))
    }

    @Test
    fun layerDrawsSharedFrameOnlyOnStaticLock() {
        assertTrue("门内补帧", drawGate.contains("if (sharedWallpaper && surface == SceneState.LOCK)"))
        assertTrue("帧取引擎最新", drawGate.contains("drawSharedWallpaper(canvas, w, h)"))
        assertTrue("帧读取口", layer.contains("WallpaperEffectHook.latestFrame()"))
        assertTrue("绑定开关", layer.contains("fun bindSharedWallpaper(on: Boolean)"))
        assertTrue("消费判定", layer.contains("fun sharedWallpaperBound(): Boolean = sharedWallpaper"))
        assertTrue("撤层清标志", layer.contains("sharedWallpaper = false"))
    }

    @Test
    fun stageBindsSharedFrameForSharedLock() {
        assertTrue("共享+有效效果", applyStatic.contains("WallpaperEffectHook.sharesWithHome() &&"))
        assertTrue("只对需构建的槽", applyStatic.contains("EffectOverlayPolicy.needsBuild(slot.id, special)"))
        assertTrue("绑定叠加", applyStatic.contains("layer.bindSharedWallpaper(true)"))
        assertTrue("请求出帧", applyStatic.contains("WallpaperEffectHook.requestSharedFrame()"))
        assertTrue("景深保留主体", applyStatic.contains("EffectOverlayPolicy.visibilityOf(state)"))
        assertTrue("边内撤共享帧", applyEffect.contains("layer.bindSharedWallpaper(false)"))
        assertTrue(
            "落帧重绘接线",
            stage.contains("WallpaperEffectHook.setFrameListener { invalidateSharedWallpaperLayers() }") &&
                stage.contains("private fun invalidateSharedWallpaperLayers()"),
        )
    }

    @Test
    fun settledKeyCarriesEffectIdentity() {
        assertTrue("键含效果槽", stage.contains("val effect: String"))
        assertTrue("统一构造", stage.contains("private fun settledKey(edge: TransitionEdge?, surface: SceneState)"))
        assertTrue(
            "身份取槽全字段",
            stage.contains("\"\${slot.id}|\${slot.specialId}|\${slot.intensity}|\${slot.spIntensity}|\${slot.wallBlur}\""),
        )
        assertEquals("无绕过统一构造的落位键", 0, Regex("SettledKey\\((edge|null),").findAll(stage).count())
    }
}
