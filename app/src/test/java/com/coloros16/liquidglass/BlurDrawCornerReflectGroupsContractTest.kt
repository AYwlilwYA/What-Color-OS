package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * BaseRoundRect 写口反射分组 + C15 四角 SDF 透传契约。
 *
 * 断言钉的是「缺 weight 不能连坐数组写口」「updatePath 独立降级」「C15 首帧材质带四角」，
 * 防止再次把互不依赖的反射塞回同一个 try。
 */
class BlurDrawCornerReflectGroupsContractTest {

    private fun hook(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/BlurDrawHook.kt",
    ).readText()

    private fun block(src: String, startMarker: String, endMarker: String): String {
        val start = src.indexOf(startMarker)
        assertTrue("缺少锚点: $startMarker", start >= 0)
        val end = src.indexOf(endMarker, start)
        assertTrue("缺少结束锚点: $endMarker", end > start)
        return src.substring(start, end)
    }

    @Test
    fun cornerRadiiGroupIsWriteReadPairedAndAllOrNothing() {
        val src = hook()
        val group = block(src, "// 组 1（必需）", "// 组 2（可选）")
        assertTrue(
            group.contains("METHOD_SET_CORNER_RADII, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType"),
        )
        assertTrue(group.contains("METHOD_SET_CORNER_RADII, FloatArray::class.java"))
        assertTrue(group.contains("METHOD_GET_CORNER_RADII"))
        val catch = group.substringAfter("catch (t: Throwable) {")
        assertTrue(catch.contains("mBaseRoundRectSetCornerRadii = null"))
        assertTrue(catch.contains("mBaseRoundRectSetCornerRadiiArray = null"))
        assertTrue(catch.contains("mBaseRoundRectGetCornerRadii = null"))
        assertFalse("必需组失败不得连坐 weight", catch.contains("mBaseRoundRectGetWeight = null"))
        assertFalse("必需组失败不得连坐 updatePath", catch.contains("mBaseDrawableUpdatePath = null"))
    }

    @Test
    fun weightGroupIsOptionalAndIsolated() {
        val src = hook()
        val group = block(src, "// 组 2（可选）", "// 组 3（独立）")
        assertTrue(group.contains("METHOD_SET_WEIGHT"))
        assertTrue(group.contains("METHOD_GET_WEIGHT"))
        val catch = group.substringAfter("catch (t: Throwable) {")
        assertTrue(catch.contains("mBaseRoundRectSetWeight = null"))
        assertTrue(catch.contains("mBaseRoundRectGetWeight = null"))
        assertFalse("weight 缺失不得清数组写口", catch.contains("mBaseRoundRectSetCornerRadiiArray = null"))
    }

    @Test
    fun updatePathGroupIsIndependent() {
        val src = hook()
        val group = block(src, "// 组 3（独立）", "// 独立 try：失败只关闭")
        assertTrue(group.contains("METHOD_UPDATE_PATH"))
        assertTrue("C15 PRE_AGSL 必须回退根包 BlurDrawable.updatePath", group.contains("CLASS_PRE_AGSL_BLUR_DRAWABLE"))
        val catch = group.substringAfter("catch (t: Throwable) {")
        assertTrue(catch.contains("mBaseDrawableUpdatePath = null"))
        assertFalse("updatePath 缺失不得清圆角写口", catch.contains("mBaseRoundRectSetCornerRadii = null"))
    }

    private fun functionBody(src: String, signature: String): String {
        val fn = src.indexOf(signature)
        assertTrue("$signature 必须在", fn >= 0)
        val next = src.indexOf("\n    private fun ", fn + signature.length)
        return src.substring(fn, if (next > fn) next else src.length)
    }

    @Test
    fun c15RegistrationCarriesUnifiedScope() {
        val body = functionBody(hook(), "private fun ensurePreAgsCanvasRegion")
        assertTrue(
            "C15 区域登记必须带上统一圆角作用域（否则 resolveCornerRadii 恒 null）",
            body.contains("isUnifiedCornerScope(host, drawable, \"preAgs\")"),
        )
    }

    @Test
    fun c15BuildPathPassesCornerRadiiToSdf() {
        val body = functionBody(hook(), "private fun buildLiquidShader")
        assertTrue("C15 首帧必须解析四角", body.contains("val cornerRadii = resolveCornerRadii(entry"))
        assertTrue("统一半径优先取四角最小值", body.contains("cornerRadii?.minRadius"))
        assertTrue("四角生效时本体不再按 CONIC 单半径", body.contains("entry.cornerIsConic && cornerRadii == null"))
        assertTrue("材质参数必须带四角", body.contains("cornerRadii = cornerRadii"))
    }
}
