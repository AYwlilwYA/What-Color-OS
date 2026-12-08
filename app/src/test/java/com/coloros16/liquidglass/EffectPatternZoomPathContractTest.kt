package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.effect.EffectCatalog
import com.coloros16.liquidglass.engine.effect.EffectTextureCatalog
import com.coloros16.liquidglass.engine.effect.EffectTextureMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * 两条绘制路径的纹理密度口径必须各自对。
 *
 * 引擎帧由系统壁纸按 1:1 上屏（真机：补偿 pz=1.1 后屏上 163.5px = 1080/(6.004×1.1)），
 * 所以引擎渲染不能做补偿；舞台自绘会把整张位图按 `effectZoom` 放大，必须按同倍数加密。
 * 两条路径都不补偿/都补偿，屏上就分别是 198/163.5，与原版 180 都不符。
 */
class EffectPatternZoomPathContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt",
    ).readText()

    private fun layer(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt",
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

    /** 引擎帧按 1:1 上屏：渲染端不得再乘锁屏壁纸缩放，否则纹理会过密。 */
    @Test
    fun enginePathDoesNotCompensatePatternZoom() {
        val text = hook()
        assertFalse("引擎渲染不传 patternZoom", text.contains("patternZoom = LOCK_PATTERN_ZOOM"))
        assertFalse("不存在锁屏补偿常量", text.contains("LOCK_PATTERN_ZOOM"))
        for (fn in listOf("requestBuild", "requestRasterFrame", "requestFlashFrame")) {
            assertFalse("$fn 不做补偿", body(text, fn).contains("patternZoom ="))
        }
    }

    /** 舞台自绘按 effectZoom 放大整张位图，纹理必须按同倍数加密。 */
    @Test
    fun stagePathCompensatesItsOwnDrawZoom() {
        val d = body(layer(), "drawEffect")
        assertTrue("密度取绘制缩放", d.contains("val pz = EffectOverlayPolicy.patternZoom(effectZoom)"))
        assertTrue("精确槽按 pz 查", d.contains("patternZoom = pz,"))
        assertTrue("回退槽也带 pz", d.contains("AodEffectOverlay.peekSameEffect("))
        assertTrue("诊断能分辨命中来源", d.contains("logEffectFit(w, h, box, where, source)"))
    }

    /** 共享壁纸由舞台自绘锁屏帧：屏上就是 1:1，画的时候也不该再多放大。 */
    @Test
    fun sharedFrameDrawsAtUnitScale() {
        val shared = body(layer(), "drawSharedWallpaper")
        assertTrue("共享帧按 1.0 画", shared.contains("bitmap.height, 1f)"))
        assertFalse("不得按锁屏缩放放大", shared.contains("SystemSceneMotion.WALLPAPER_SCALE_LOCK"))
    }

    /**
     * 用真实方格纹规格重算三条口径的屏上周期。
     *
     * 引擎 1:1 未补偿 = 180（原版）；舞台 zoom=1.1 且补偿 = 180；
     * 舞台不补偿 = 198。数字与真机实测一致，钉死「只有舞台需要补偿」。
     */
    @Test
    fun positiveControlOnlyStageNeedsCompensation() {
        val spec = EffectTextureCatalog.find(EffectCatalog.LOCK_WP_GRID)!!
        val nx = EffectTextureMath.normalScale(spec, 482, 482, 1080, 2376)[0]
        val lockZoom = SystemSceneMotion.WALLPAPER_SCALE_LOCK

        fun enginePeriod(pz: Float, display: Float): Int =
            (1080f / (nx * spec.glassScale * pz) * display).roundToInt()

        fun stagePeriod(zoom: Float, pz: Float): Int {
            val inFrame = 327f / (nx * spec.glassScale * pz)
            return (inFrame * (1080f / 327f) * zoom).roundToInt()
        }

        assertEquals("引擎 1:1 未补偿 = 原版 180", 180, enginePeriod(1f, 1f))
        assertEquals("引擎误加补偿 = 过密 164", 164, enginePeriod(1.1f, 1f))
        assertEquals("舞台 zoom=1.1 且补偿 = 180", 180, stagePeriod(lockZoom, lockZoom))
        assertEquals("舞台 zoom=1.1 不补偿 = 198", 198, stagePeriod(lockZoom, 1f))
    }

    /**
     * 采样层必须真的把 `patternZoom` 乘进铺贴次数，而不是只挂在缓存键上。
     *
     * 用 120×1 锯齿原图按真实规格采样一条长行（3270px），对 R 通道做自相关取主周期：
     * pz=1.0 应约 372px（3270/8.79），pz=1.1 应约 338px（3270/9.67）。周期若停在 372
     * 说明 pz 只进了缓存键、没进采样。
     */
    @Test
    fun samplingActuallyAppliesPatternZoom() {
        val spec = EffectTextureCatalog.find(EffectCatalog.LOCK_WP_STRIPES_COARSE)!!
        val srcW = 120
        val pixels = IntArray(srcW) { i ->
            val r = (i * 255) / (srcW - 1)
            (0xFF shl 24) or (r shl 16) or (0x80 shl 8) or 0x80
        }

        fun rampPeriod(pz: Float): Int {
            val n = 3270
            val out = EffectTextureMath.sampleGrid(pixels, srcW, 1, spec, n, 1, pz)
            val r = DoubleArray(n) { ((out[it] ushr 16) and 0xFF).toDouble() }
            val mean = r.average()
            val d = DoubleArray(n) { r[it] - mean }
            var bestLag = 0
            var bestCorr = -2.0
            for (lag in 150..500) {
                var num = 0.0
                var aa = 0.0
                var bb = 0.0
                for (i in 0 until n - lag) {
                    num += d[i] * d[i + lag]
                    aa += d[i] * d[i]
                    bb += d[i + lag] * d[i + lag]
                }
                val corr = if (aa > 0 && bb > 0) num / kotlin.math.sqrt(aa * bb) else 0.0
                if (corr > bestCorr) { bestCorr = corr; bestLag = lag }
            }
            return bestLag
        }

        val p0 = rampPeriod(1f)
        val p11 = rampPeriod(1.1f)
        assertTrue("pz=1.0 周期约 372，实测 $p0", p0 in 360..385)
        assertTrue("pz=1.1 周期约 338，实测 $p11", p11 in 326..350)
        assertTrue("pz=1.1 必须比 pz=1.0 更密", p11 < p0)
    }
}
