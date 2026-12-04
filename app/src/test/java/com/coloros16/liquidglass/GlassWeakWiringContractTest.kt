package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 液态效果减弱两开关的消费链：配置 → 舞台 / 锁屏壁纸链 / 预览 → 设置页。
 *
 * 判据：开关必须有真实消费点，且只打液态特殊效果。
 */
class GlassWeakWiringContractTest {

    private fun read(path: String): String =
        File(path).readText().replace("\r\n", "\n")

    private val stage = read("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt")
    private val wallpaper = read("src/main/kotlin/com/coloros16/liquidglass/hook/WallpaperEffectHook.kt")
    private val preview = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
    private val controller = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodDisplayController.kt")
    private val ui = read("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodSettingsUi.kt")
    private val strings = read("src/main/res/values/strings.xml")

    @Test
    fun `舞台按面取减弱强度`() {
        assertTrue("舞台必须走统一策略", stage.contains("GlassWeakPolicy.intensity("))
        assertTrue("按当前面取开关", stage.contains("staticState(layer)"))
        assertTrue("读息屏开关", stage.contains("settings?.aodGlassWeak == true"))
        assertTrue("读锁屏开关", stage.contains("settings?.lockGlassWeak == true"))
        assertTrue(
            "绑定用减弱后的强度",
            stage.contains("layer.bindEffect(\n            drawId, visibility, special, spIntensity"),
        )
        assertTrue("请求也用减弱后的强度", stage.contains("specialIntensity = spIntensity"))
    }

    @Test
    fun `锁屏壁纸链只按锁屏开关`() {
        assertTrue("壁纸链必须走统一策略", wallpaper.contains("GlassWeakPolicy.intensity("))
        assertTrue("壁纸链是锁屏面", wallpaper.contains("SceneState.LOCK"))
        assertTrue(wallpaper.contains("settings.aodGlassWeak"))
        assertTrue(wallpaper.contains("settings.lockGlassWeak"))
    }

    @Test
    fun `预览按当前面且法线场同口径`() {
        assertTrue("预览统一入口", preview.contains("private fun effectiveSpecialIntensity()"))
        assertTrue(
            "按预览当前面取开关",
            preview.contains(
                "GlassWeakPolicy.intensity(\n        scene, lockSpecialEffect, lockSpecialIntensity, aodGlassWeak, lockGlassWeak,",
            ),
        )
        assertTrue("效果层用减弱强度", preview.contains("val spIntensity = effectiveSpecialIntensity()"))
        assertTrue(
            "法线场也要用减弱强度",
            preview.contains("LiquidEffectRenderer.normalField(base.width, base.height, intensity, 0f)"),
        )
        assertTrue(controller.contains("preview.aodGlassWeak = effects.aodGlassWeak"))
        assertTrue(controller.contains("preview.lockGlassWeak = effects.lockGlassWeak"))
    }

    @Test
    fun `设置页两开关不再是占位`() {
        assertTrue("息屏开关读取", ui.contains("{ it.aodGlassWeak }"))
        assertTrue("息屏开关写回", ui.contains("{ s, v -> s.aodGlassWeak = v }"))
        assertTrue("锁屏开关读取", ui.contains("{ it.lockGlassWeak }"))
        assertTrue("锁屏开关写回", ui.contains("{ s, v -> s.lockGlassWeak = v }"))
        assertFalse("占位必须撤掉", ui.contains("AodItem.Stub(R.string.settings_aod_glass_weak)"))
        assertFalse("占位必须撤掉", ui.contains("AodItem.Stub(R.string.settings_aod_glass_weak_lock)"))
        assertTrue(strings.contains("settings_aod_glass_weak_desc"))
        assertTrue(strings.contains("settings_aod_glass_weak_lock_desc"))
    }

    @Test
    fun `减弱只认液态效果`() {
        val policy = read("src/main/kotlin/com/coloros16/liquidglass/engine/effect/GlassWeakPolicy.kt")
        assertTrue(policy.contains("specialId != EffectCatalog.LOCK_SP_LIQUID"))
        assertTrue("系数与安全态同档", policy.contains("const val WEAK_SCALE = 0.25f"))
        assertTrue("纯 JVM 不引 android", !policy.contains("import android."))
    }
}
