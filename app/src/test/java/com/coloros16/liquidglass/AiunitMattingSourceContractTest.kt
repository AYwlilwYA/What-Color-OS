package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 抠图来源契约：调用面必须保住实测出来的三条前提。
 *
 * 评分门槛在插件内，低于 2.5 一律拒绝；类加载父级换成系统加载器会命中宿主进程的旧 Kotlin；
 * 授权样式不置 0 时服务端按应用白名单拒绝系统进程。
 */
class AiunitMattingSourceContractTest {

    private fun source(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AiunitMattingSource.kt",
    ).readText()

    @Test
    fun `评分按未打分哨兵传入`() {
        val text = source()
        assertTrue(text.contains("private const val UNSCORED = 10f"))
        assertTrue(text.contains("method.invoke(instance, false, source, UNSCORED, IntArray(0))"))
    }

    @Test
    fun `只走五参重载`() {
        val text = source()
        assertTrue(text.contains("java.lang.Float.TYPE,"))
        assertTrue(text.contains("IntArray::class.java,"))
        assertFalse(text.contains("getMethod(\"matting\", java.lang.Boolean.TYPE, Bitmap::class.java)"))
    }

    @Test
    fun `类加载父级取引导加载器`() {
        assertTrue(source().contains("ClassLoader.getSystemClassLoader().parent"))
    }

    @Test
    fun `授权样式置内部样式`() {
        val text = source()
        assertTrue(text.contains("field.set(null, \"0\")"))
        assertTrue(text.contains("oplus.permission.OPLUS_COMPONENT_SAFE"))
    }
}
