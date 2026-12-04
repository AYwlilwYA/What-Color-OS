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
    fun slotCacheOnlyServesLockEngine() {
        // 桌面引擎在取槽之前就放行，锁屏槽缓存不会被桌面调用污染。
        val passAt = hook.indexOf("sourceFlagOf(engine) != SOURCE_FLAG_LOCK")
        val slotAt = hook.indexOf("val slot = currentSlot()", passAt)
        assertTrue("放行判定在取槽之前", passAt >= 0 && slotAt > passAt)
        assertFalse("不得按桌面壁纸开关绕过面判定", hook.contains("if (wallpaperInfo != null) return@intercept"))
    }
}
