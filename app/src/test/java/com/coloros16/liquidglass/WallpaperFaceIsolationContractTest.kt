package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 锁屏壁纸效果不得画到桌面。
 *
 * 系统 `ImageWallpaper$CanvasEngine#getSourceFlag()` 返回 2=锁屏 / 1=桌面，
 * 两个引擎各画一面；拦截入口不判面就会把锁屏效果替换进桌面壁纸帧。
 */
class WallpaperFaceIsolationContractTest {

    private val hook = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt",
    ).readText()

    @Test
    fun engineSourceFlagIsResolved() {
        assertTrue("解析 getSourceFlag", hook.contains("getDeclaredMethod(\"getSourceFlag\")"))
        assertTrue("锁屏常量=2", hook.contains("SOURCE_FLAG_LOCK = 2"))
        assertTrue("解析失败留日志", hook.contains("getSourceFlag 解析失败"))
    }

    @Test
    fun desktopEnginePassesThroughUntouched() {
        assertTrue(
            "非锁屏引擎放行原图",
            Regex("""sourceFlagOf\(engine\) != SOURCE_FLAG_LOCK\)\s*\{\s*return@intercept chain\.proceed\(\)""")
                .containsMatchIn(hook.replace("\r\n", "\n")),
        )
    }

    @Test
    fun faceVerdictLogsOnChangeOnly() {
        assertTrue("按引擎按值判重", hook.contains("if (engineSources[engine] != flag)"))
        assertTrue("日志带面名", hook.contains("engine source="))
        assertTrue("日志带 flags", hook.contains("flags=\$flags"))
    }

    @Test
    fun followDesktopKeepsOldBehaviour() {
        assertTrue(
            "跟随桌面不判面",
            hook.contains("if (!lockWallpaperIndependent()) return SOURCE_FLAG_LOCK"),
        )
        assertTrue(
            "独立性看锁屏壁纸 id",
            hook.contains("getWallpaperId(WallpaperManager.FLAG_LOCK) > 0"),
        )
        assertTrue("换壁纸清判面缓存", hook.contains("lockIndependentReadAt = 0L"))
    }

    @Test
    fun oldBehaviourIsKeptWhenMethodMissing() {
        assertTrue("解析失败退锁屏", hook.contains("?: return SOURCE_FLAG_LOCK"))
        assertTrue("异常退锁屏", hook.contains("} catch (t: Throwable) {\n            SOURCE_FLAG_LOCK"))
    }

    @Test
    fun builtFrameIsRedrawnOnRequestingEngine() {
        // 静态壁纸平时不重绘：构建完成的帧必须回到发起请求的引擎重画，否则永远不上屏。
        assertTrue(
            "构建前记录请求引擎",
            hook.contains("engineRef = WeakReference(engine)\n        if (slot.specialId != null) frameOwner = WeakReference(engine)"),
        )
        assertTrue(
            "完成后回到请求引擎重画",
            hook.contains("// 静态壁纸平时不重绘，构建完必须回到发起请求的引擎上重画一次。\n                    triggerRedraw(engine)"),
        )
        assertFalse(
            "不得只按上一次拦截的引擎重画",
            hook.contains("engineRef?.get()?.let(::triggerRedraw)\n                } else {"),
        )
    }

    @Test
    fun slotCacheOnlyServesLockEngine() {
        // 桌面引擎在取槽之前就放行，锁屏槽缓存不会被桌面调用污染。
        val passAt = hook.indexOf("sourceFlagOf(engine) != SOURCE_FLAG_LOCK")
        val slotAt = hook.indexOf("val slot = currentSlot()", passAt)
        assertTrue("放行判定在取槽之前", passAt >= 0 && slotAt > passAt)
        assertFalse("不得按桌面壁纸开关绕过面判定", hook.contains("if (wallpaperInfo != null) return@intercept"))
    }
}
