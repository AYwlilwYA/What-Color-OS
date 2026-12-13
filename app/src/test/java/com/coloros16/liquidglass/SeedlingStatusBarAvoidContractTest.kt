package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 状态栏图标避让契约：复用宿主 HiddenIconDispatcher.setHiddenIconAreas 换参数，
 * 接管开且有岛矩形才替换，其余原样放行；岛窗口提供按需读取的占位矩形。
 */
class SeedlingStatusBarAvoidContractTest {

    private fun avoid(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingStatusBarAvoid.kt",
    ).readText()

    private fun window(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingIslandWindow.kt",
    ).readText()

    private fun takeover(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/SeedlingTakeoverHook.kt",
    ).readText()

    @Test
    fun hooksHostHiddenIconDispatcher() {
        val src = avoid()
        assertTrue(src.contains("com.oplus.systemui.statusbar.seeding.HiddenIconDispatcherImpl"))
        assertTrue(src.contains("\"setHiddenIconAreas\""))
    }

    @Test
    fun replacesArgWithIslandRect() {
        val src = avoid()
        assertTrue("须替换第二个参数为岛矩形", src.contains("args[1] = arrayListOf(rect ?: Rect())"))
        assertTrue("须调 proceed(args)", src.contains("chain.proceed(args)"))
        assertFalse("不许无条件替换", src.contains("args[1] = listOf("))
    }

    @Test
    fun gatedByTakeoverAndClearsWhenNoIsland() {
        val src = avoid()
        assertTrue("接管关须原样放行", src.contains("if (!SeedlingTakeoverHook.takeoverEnabled()) return@intercept chain.proceed()"))
        assertTrue("无岛时清空占位", src.contains("rect ?: Rect()"))
        assertTrue("矩形宽为 0 视为不占位", src.contains("if (r.width() > 0) r else null"))
    }

    @Test
    fun activePushPathExists() {
        val src = avoid()
        assertTrue("须有主动推送入口", src.contains("fun pushOccupy()"))
        assertTrue("须经反射直调宿主方法", src.contains("m.invoke(d, loc, arrayListOf("))
    }

    @Test
    fun windowProvidesOccupyRectAndGuardsEmpty() {
        val src = window()
        assertTrue("须暴露占位矩形", src.contains("fun currentStatusBarOccupyRect()"))
        assertTrue("撤窗/隐待机不占位", src.contains("if (!attached || recallOnlyMode || bodyAlphaSpring.target <= 0.01f || !rectSpringInitialized) return null"))
        assertTrue("取目标值使避让在动画开始即到位", src.contains("rectSpring.w.target"))
        assertTrue("目标确立后主动推送", src.contains("SeedlingStatusBarAvoid.pushOccupy()"))
    }

    @Test
    fun queryChannelIsInstanceIndependent() {
        val src = avoid()
        assertTrue("须挂查询侧 getHiddenAreas", src.contains("getMethod(\"getHiddenAreas\""))
        assertTrue("查询通道独立安装，失败不拖垮整体", src.contains("query channel unavailable"))
        assertTrue("查询侧顺带缓存实例", src.contains("if (dispatcher == null) dispatcher = it"))
        assertTrue("已有原生中间区域须被替换而非叠加", src.contains("if (ours && !replaced)"))
        assertTrue("无原生区域时追加我们的矩形", src.contains("if (!replaced) out.add(rect)"))
    }

    @Test
    fun pushSkipIsObservable() {
        val src = avoid()
        assertTrue(src.contains("push skipped (\$reason)"))
        assertTrue(src.contains("logSkip(\"no-dispatcher\")"))
        assertTrue(src.contains("private fun logSkip(reason: String)"))
    }

    @Test
    fun installedFromTakeoverAndWiredToWindow() {
        val src = takeover()
        assertTrue("接管安装须接状态栏避让", src.contains("SeedlingStatusBarAvoid.install(api, classLoader)"))
        assertTrue("须绑定岛窗口矩形", src.contains("SeedlingStatusBarAvoid.occupyRectProvider = { SeedlingIslandWindow.currentStatusBarOccupyRect() }"))
    }
}
