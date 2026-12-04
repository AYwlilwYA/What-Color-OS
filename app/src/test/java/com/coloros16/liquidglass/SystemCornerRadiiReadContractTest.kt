package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 系统四角读侧契约：四 getter + provider 兜底、注册链落 entry、两处消费点优先模块配置、
 * 写穿门只剩四角独立开关（旧统一圆角总闸已删）。
 */
class SystemCornerRadiiReadContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText()

    private fun functionBody(src: String, signature: String): String {
        val fn = src.indexOf(signature)
        assertTrue("$signature 必须在", fn >= 0)
        val next = src.indexOf("\n    private fun ", fn + signature.length)
        return src.substring(fn, if (next > fn) next else src.length)
    }

    @Test
    fun readsFourGettersAndProviderFallback() {
        val src = hook()
        val body = functionBody(src, "private fun resolveSystemCornerRadii(")
        assertTrue(body.contains("mBlurConfigGetLeftTopCornerRadius"))
        assertTrue(body.contains("mBlurConfigGetRightTopCornerRadius"))
        assertTrue(body.contains("mBlurConfigGetRightBottomCornerRadius"))
        assertTrue(body.contains("mBlurConfigGetLeftBottomCornerRadius"))
        assertTrue("均匀/不可读时必须回退 provider", body.contains("providerCornerRadii(cfg)"))
        assertTrue("非均匀阈值必须是 0.5px", src.contains("SYSTEM_RADII_EPS = 0.5f"))
        val provider = functionBody(src, "private fun providerCornerRadii(")
        assertTrue(provider.contains("mBaseRoundRectGetCornerRadii"))
        assertTrue(provider.contains("mRoundRectOutlineProviderRadiiField"))
        assertTrue("8 值数组取 0/2/4/6", provider.contains("arr[0], arr[2], arr[4], arr[6]"))
    }

    @Test
    fun registrationsCarrySystemRadii() {
        val src = hook()
        assertEquals(
            "三条注册链都要把系统四角刷进 entry/previous",
            3,
            Regex("applySystemCornerRadii\\(entry, previous,").findAll(src).count(),
        )
        assertTrue("C15 登记也要带系统四角", src.contains("entry.systemCornerRadii = pathRadii"))
        assertTrue("注册链读取走 TTL 缓存", src.contains("systemRadiiCache"))
    }

    @Test
    fun consumersPreferModuleRadiiThenSystem() {
        val src = hook()
        val count = Regex(
            "resolveCornerRadii\\(entry, viewport\\.width\\(\\), viewport\\.height\\(\\)\\)\\s*\\n\\s*\\?: entry\\.systemCornerRadii",
        ).findAll(src).count()
        assertEquals("C16 computeGeometry 与 C15 buildLiquidShader 两处都要回退系统四角", 2, count)
    }

    @Test
    fun writeThroughGatedOnlyByIndependentSwitch() {
        val src = hook()
        val body = functionBody(src, "private fun applyUnifiedCornerToProxy")
        assertTrue("门 1 必须是四角独立开关", body.contains("!Prefs.cornerShapeIndependent(api)"))
        assertTrue("写穿分支必须是四角数组", body.contains("writeUnifiedCornerRadiiToConfig("))
        assertTrue("旧总闸已删：不得再读单值统一半径", !src.contains("Prefs.unifiedCornerPx"))
        assertTrue("旧总闸已删：不得再算单值统一半径", !src.contains("Prefs.unifiedCornerRadius"))
        assertTrue(
            "系统非均匀形状不再写穿让位（改由渲染侧回退系统四角）",
            !body.contains("resolveSystemCornerRadii(cfg)"),
        )
    }
}
