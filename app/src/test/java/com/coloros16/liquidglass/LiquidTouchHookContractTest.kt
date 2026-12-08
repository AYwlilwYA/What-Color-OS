package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 液态 Q弹 hook 接线契约：触摸只观察不消费、回弹泵非常驻、逐帧只做半分辨率重采样。
 */
class LiquidTouchHookContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt",
    ).readText()

    private fun overlay(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodEffectOverlay.kt",
    ).readText()

    private fun body(text: String, name: String): String {
        val at = text.indexOf("private fun $name(")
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

    @Test
    fun touchSourceIsRootViewAndObserveOnly() {
        val text = hook()
        val mount = body(text, "mountLiquidTouchSource")
        assertTrue("挂锁屏根视图（final 覆写）", mount.contains("NotificationShadeWindowView"))
        assertTrue("按具体类取 dispatchTouchEvent", mount.contains("\"dispatchTouchEvent\""))
        assertTrue("只做观察后继续原链", mount.contains("chain.proceed()"))
        assertFalse("不得吞掉原链", mount.contains("return true"))
        val touch = body(text, "noteLiquidTouch")
        assertTrue("只在按下时给冲量", touch.contains("MotionEvent.ACTION_DOWN"))
        assertTrue("归一化到屏幕", touch.contains("displayMetrics"))
        assertTrue("冲量用引擎真值", touch.contains("SpringLattice.TOUCH_IMPULSE_X"))
    }

    @Test
    fun pumpRunsOnlyWhileSpringMoves() {
        val text = hook()
        assertTrue("帧回调用 Choreographer", text.contains("Choreographer.getInstance().postFrameCallback"))
        assertTrue("位移落零即停", text.contains("LIQUID_STOP_DISPLACEMENT"))
        assertTrue("按最大位移判停", text.contains("maxAbsDisplacement()"))
        assertFalse("帧泵不是常驻循环", text.contains("while (true)"))
        assertFalse("不靠定时器补帧", text.contains("postDelayed(rasterSettle, 260L) { liquid"))
    }

    @Test
    fun framesOnlyResampleHalfResolutionBase() {
        val text = hook()
        val warp = body(text, "ensureLiquidWarpBase")
        assertTrue("低分辨率底图", warp.contains("base.width / LIQUID_WARP_DIVISOR"))
        assertTrue("四分之一分辨率", text.contains("LIQUID_WARP_DIVISOR = 4"))
        assertTrue("逐帧渲染节流", text.contains("LIQUID_FRAME_MIN_MS"))
        assertTrue("缓存像素复用", warp.contains("getPixels(buffer"))
        val frame = body(text, "requestLiquidFrame")
        assertTrue("只做位移重采样", frame.contains("LiquidEffectMath.warpPixels"))
        assertTrue("逐帧快照避免跨线程", frame.contains("lattice.snapshot()") || text.contains("lattice.snapshot()"))
        assertTrue("缓存单飞", frame.contains("liquidLoading.compareAndSet"))
    }

    @Test
    fun liquidFrameIsCachedAsCurrent() {
        val text = hook()
        assertTrue("液态帧键", text.contains("\"liquid|"))
        val current = body(text, "isLiquidFrameCurrent")
        assertTrue("只认液态槽", current.contains("LOCK_SP_LIQUID"))
        assertTrue("拦截条件含液态帧", text.contains("isLiquidFrameCurrent(slot, frame.key, cached)"))
    }

    @Test
    fun liquidTapRippleWiredIntoFrames() {
        val text = hook()
        val touch = body(text, "noteLiquidTouch")
        assertTrue("按下落一个涟漪", touch.contains("ensureLiquidTapRipple()") && touch.contains(".tap(u, v)"))
        assertTrue("帧泵推进涟漪", text.contains("liquidTapRipple") && text.contains("ripple?.step(dt)"))
        assertTrue("涟漪强度参与判停", text.contains("LIQUID_TAP_STOP_STRENGTH"))
        val field = body(text, "liquidField")
        assertTrue("涟漪按焦散法线方向", field.contains("LiquidEffectMath.tapFieldWithNormals("))
        assertTrue("法线场缺失退回径向", field.contains("LiquidEffectMath.tapField("))
        assertTrue("底图换代时算法线场", text.contains("LiquidEffectMath.normalField("))
        assertTrue("格子与涟漪叠加", field.contains("snapshot.displacementAt") && field.contains("out[0] += tmp[0]"))
    }

    @Test
    fun overlayForwardsDisplacementAndTime() {
        val text = overlay()
        val render = body(text, "renderLiquid")
        assertTrue("渲染器收到时间", render.contains("timeSeconds = timeSeconds"))
        assertTrue("渲染器收到位移场", render.contains("displacement = displacement"))
        assertTrue("渲染器收到主体掩码", render.contains("mask = mask"))
        assertTrue("按范围策略取掩码", text.contains("subjectMask(source, widthPx, heightPx)"))
        assertTrue("抠图失败退避", text.contains("MASK_RETRY_MS"))
        assertTrue("对外入口带液态参数", text.contains("liquidDisplacement: LiquidEffectMath.Field?"))
    }

    @Test
    fun frameCacheKeysCarrySlotIdentity() {
        val text = hook()
        assertTrue("槽位身份函数", text.contains("private fun slotIdentity(slot: Slot)"))
        assertTrue(
            "光栅帧键含身份与素材版次",
            text.contains("slotIdentity(slot)") && text.contains("mv\${RasterMediaStore.version}"),
        )
        assertTrue("液态帧键含身份", text.contains("liquidFrameKey(entry.identity"))
        assertTrue("身份含双强度", text.contains("slot.intensity") && text.contains("slot.spIntensity"))
        val build = body(text, "requestBuild")
        assertTrue("素材版次变化要重建光栅底图", build.contains("rasterMediaVersion != version"))
    }
}
