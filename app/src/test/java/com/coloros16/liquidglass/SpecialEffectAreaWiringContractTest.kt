package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 特殊效果四维度的消费接线：防止再出现「配置可写、渲染零消费」。
 *
 * 只看源码接线事实（谁读 area、谁传 mask/pattern、重建键是否含素材版次），
 * 数值语义由 `EffectAreaPolicyTest` / `SpecialAssetTest` 覆盖。
 */
class SpecialEffectAreaWiringContractTest {

    private fun read(path: String): String =
        File(path).readText().replace("\r\n", "\n")

    private val overlay = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodEffectOverlay.kt")
    private val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
    private val transition = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodTransitionLayer.kt")
    private val wallpaper = read("src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt")
    private val store = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/SpecialAssetStore.kt")
    private val prefs = read("src/main/kotlin/com/coloros16/liquidglass/config/Prefs.kt")

    @Test
    fun overlayResolvesAreaThroughPolicy() {
        assertTrue("按族判定范围", overlay.contains("EffectAreaPolicy.kindOf(specialArea, family)"))
        assertTrue("自定义缺素材退整屏", overlay.contains("EffectAreaPolicy.effectiveKind(specialArea, family, customMask != null)"))
        assertTrue("自定义蒙版来自 prefs 素材", overlay.contains("SpecialAssetStore.mask(api, widthPx, heightPx)"))
        assertTrue("背景取反", overlay.contains("subjectMask(source, widthPx, heightPx)?.inverted()"))
    }

    @Test
    fun liquidTakesResolvedMask() {
        assertTrue("液态签名带掩码", overlay.contains("mask: SubjectMask?,"))
        assertTrue("液态渲染器吃入参掩码", overlay.contains("mask = mask,"))
        assertTrue("舞台传 area 给液态", overlay.contains("liquidTime, liquidDisplacement, areaMask,"))
    }

    @Test
    fun rasterAndFlashBlendByMask() {
        assertTrue("逐像素回混", overlay.contains("blendMasked(source, out, areaMask)"))
        assertTrue("回混函数存在", overlay.contains("private fun blendMasked("))
        assertTrue("按掩码取效果/原图", overlay.contains("effect * m + base * (1f - m)"))
        assertTrue("非液态才回混", overlay.contains("areaMask != null && out != null && !liquid"))
        // 渲染器产物来自 createBitmap(int[]) 是不可变位图，原地 setPixels 会抛 IllegalStateException。
        assertTrue("回混产出新位图", overlay.contains("return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)"))
        assertFalse("不得原地写不可变效果层", overlay.contains("effect.setPixels("))
        assertTrue("回混后回收未混合层", overlay.contains("masked !== out"))
    }

    @Test
    fun d5TakesPatternPixels() {
        assertTrue("仅 D5 读图案", overlay.contains("if (flashStyle == 5) SpecialAssetStore.pattern(api)"))
        assertTrue("图案进渲染器", overlay.contains("pattern = pattern?.pixels,"))
        assertTrue("图案尺寸进渲染器", overlay.contains("patternWidth = pattern?.width ?: 0,"))
    }

    @Test
    fun stageAndWallpaperForwardArea() {
        assertTrue("舞台效果请求带 area", stage.contains("specialArea = settings?.specialArea ?: com.coloros16.liquidglass.engine.effect.EffectSettings.AREA_AUTO,"))
        assertTrue("舞台绑定带 area", stage.contains("specialArea = settings?.specialArea"))
        assertTrue("转场层接收 area", transition.contains("specialArea: String = com.coloros16.liquidglass.engine.effect.EffectSettings.AREA_AUTO,"))
        assertTrue("转场层透传 area", transition.contains("specialArea = effectSpecialArea,"))
        assertTrue("壁纸槽带 area", wallpaper.contains("val specialArea: String,"))
        assertTrue("壁纸重建键含 area 与素材版次", wallpaper.contains("|\${slot.specialArea}|rg\${slot.refractionGear}|sa\${SpecialAssetStore.version}"))
        assertTrue("壁纸逐帧渲染带 area", wallpaper.contains("specialArea = slot.specialArea,"))
    }

    @Test
    fun storeIsLazyAndVersioned() {
        assertTrue("TTL 惰性读", store.contains("private const val TTL_MS = 2000L"))
        assertTrue("文本变化自增版次", store.contains("version++"))
        assertTrue("读的是蒙版键", store.contains("Prefs.KEY_EFFECT_SPECIAL_MASK"))
        assertTrue("读的是图案键", store.contains("Prefs.KEY_EFFECT_SPECIAL_PATTERN"))
        assertFalse("不得定时轮询", store.contains("Thread.sleep") || store.contains("postDelayed"))
        assertTrue("prefs 键常量", prefs.contains("const val KEY_EFFECT_SPECIAL_MASK"))
        assertTrue("prefs 键常量", prefs.contains("const val KEY_EFFECT_SPECIAL_PATTERN"))
    }
}
