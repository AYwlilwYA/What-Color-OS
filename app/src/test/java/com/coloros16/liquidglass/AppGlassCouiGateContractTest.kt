package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppGlassCouiGateContractTest {

    private val src: String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/AppGlassHook.kt").readText()

    @Test
    fun couiMaterialBlurGateIsForced() {
        assertTrue(
            "材质模糊开关必须被 hook，否则夜间回落实底遮死模糊",
            src.contains("""METHOD_IS_MATERIAL_BLUR_ENABLED = "isMaterialBlurEnabled""""),
        )
        assertTrue(src.contains("mountCouiBlurColorGates(api, classLoader, clazz)"))
    }

    @Test
    fun couiCrossWindowBlurBridgeIsForced() {
        assertTrue(
            "跨窗口模糊判定桥必须被 hook（静态桥 → WindowManager.isCrossWindowBlurEnabled）",
            src.contains("""CLASS_COUI_UIUTIL_CROSS_WINDOW = "com.coui.appcompat.uiutil.c""""),
        )
        assertTrue(src.contains("getMethod(METHOD_CROSS_WINDOW_BLUR, WindowManager::class.java)"))
    }

    @Test
    fun couiBlurColorBranchIsForcedBeforeOriginal() {
        assertTrue(src.contains("""METHOD_SET_BLUR_ENABLE = "setBlurEnable""""))
        assertTrue(src.contains("""FIELD_COUI_SETTING_BLUR_STATE = "mSettingBlurState""""))
        assertTrue(src.contains("""FIELD_COUI_WINDOW_BLUR_ENABLE = "mWindowBlurEnable""""))
        assertTrue(
            "setBlurEnable 原调用前必须把两个门控字段置真，跨窗口监听回调会把字段改回 false",
            src.contains("settingField.setBoolean(self, true)") &&
                src.contains("windowField.setBoolean(self, true)"),
        )
        val forceAt = src.indexOf("settingField.setBoolean(self, true)")
        val proceedAt = src.indexOf("chain.proceed()", forceAt)
        assertTrue("字段强制必须先于原调用执行", forceAt >= 0 && proceedAt > forceAt)
    }

    @Test
    fun couiMaterialParamsAreNeutralized() {
        assertTrue(
            "材质参数必须被接管，否则 COLORDODGE + 高不透明 mix 把背板刷成实面色板",
            src.contains("""CLASS_OPLUS_BLUR_PARAM = "com.oplus.graphics.OplusBlurParam"""") &&
                src.contains("""METHOD_SET_MATERIAL_PARAMS = "setMaterialParams""""),
        )
        assertTrue(src.contains("args[0] = COUI_BLEND_MODE_DEFAULT"))
        assertTrue(src.contains("args[1] = floatArrayOf(0f, 0f, 0f, 0f)"))
        assertTrue(src.contains("args[2] = floatArrayOf(1f, 1f, 1f, COUI_GLASS_FROST_ALPHA)"))
        assertTrue(
            "白霜必须是低 alpha 薄霜，不能变回实底",
            src.contains("COUI_GLASS_FROST_ALPHA = 0.15f") &&
                src.contains("COUI_BLEND_MODE_DEFAULT = 0"),
        )
    }

    @Test
    fun couiBlurRadiusIsClamped() {
        assertTrue(src.contains("""METHOD_UPDATE_BLUR_STATE = "updateBlurState""""))
        assertTrue(src.contains("""FIELD_COUI_BLUR_RADIUS = "mBlurRadius""""))
        assertTrue(src.contains("radiusField.setInt(self, cap)"))
        assertTrue(
            "宿主 240dp 模糊会把背板糊成一片，必须收窄",
            src.contains("COUI_GLASS_BLUR_DP = 36f"),
        )
    }
}
