package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.effect.LiquidEffectMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 液态折射档接线契约：设置字段 → hook 两路 → 预览，任一路断开都不得当成已接入。
 *
 * 档位数值真值见 [LiquidEffectMath.causticStrengthFor]（原版 `refractionGear` 四档表）。
 */
class LiquidRefractionWiringContractTest {

    private fun src(path: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$path").readText()

    @Test
    fun hookStageConsumesSetting() {
        val stage = src("hook/aod/AodStageHook.kt")
        assertTrue("舞台效果层必须读设置里的折射档", stage.contains("settings?.liquidRefraction"))
        assertTrue("舞台绑定要带档位", stage.contains("refractionGear = refractionGear"))
    }

    @Test
    fun wallpaperSurfaceConsumesSetting() {
        val hook = src("hook/WallpaperEffectHook.kt")
        assertTrue("壁纸槽必须读设置里的折射档", hook.contains("settings.liquidRefraction"))
        assertTrue("壁纸帧渲染要带档位", hook.contains("refractionGear = slot.refractionGear"))
        assertTrue("档位变化必须让帧缓存失效", hook.contains("|rg\${slot.refractionGear}|sa\${SpecialAssetStore.version}"))
    }

    @Test
    fun overlayThreadsGearIntoKeyAndRenderer() {
        val overlay = src("hook/aod/AodEffectOverlay.kt")
        assertTrue("效果层键要含档位，否则换档复用旧图", overlay.contains("rg=\$refractionGear"))
        assertTrue("渲染器调用要带档位", overlay.contains("refractionGear = refractionGear"))
    }

    @Test
    fun previewConsumesSameGear() {
        val preview = src("ui/aod/AodPreviewView.kt")
        val controller = src("ui/aod/AodDisplayController.kt")
        assertTrue("预览渲染要带档位", preview.contains("refractionGear = liquidRefraction"))
        assertTrue("预览层键要含档位", preview.contains("rg=\$liquidRefraction"))
        assertTrue("控制器要把设置灌进预览", controller.contains("preview.liquidRefraction = effects.liquidRefraction"))
    }

    @Test
    fun settingsPageExposesGear() {
        val ui = src("ui/aod/AodSettingsUi.kt")
        assertTrue("设置页要有档位项", ui.contains("AodItem.SpecialRefraction"))
        assertTrue("档位选项要有四档", ui.contains("settings_aod_refraction_level4"))
    }

    @Test
    fun previewRetriesDroppedRebuild() {
        val preview = src("ui/aod/AodPreviewView.kt")
        assertTrue("建层期间来的新配置要挂起", preview.contains("effectPending = true"))
        assertTrue("建层结束按最新配置补建", preview.contains("effect layer rebuild for pending config"))
    }

    @Test
    fun defaultGearKeepsLegacyOutput() {
        val legacy = LiquidEffectMath.paramsFor(1f)
        val explicit = LiquidEffectMath.paramsFor(1f, LiquidEffectMath.DEFAULT_REFRACTION_GEAR)
        assertEquals(legacy.caustic, explicit.caustic, 0f)
    }
}
