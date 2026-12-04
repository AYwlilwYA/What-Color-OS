package com.coloros16.liquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 用户照片解码失败的可恢复性契约。
 *
 * 治的缺陷是：解码失败后受理键仍记着原 URI ⇒ 本次进程生命周期内永不重试。
 * 提供方是模块 App 进程，被强停时读不到，等它起来后必须能自行恢复。
 */
class PhotoDecodeRetryContractTest {

    private fun world(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt",
    ).readText()

    private fun backoff(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/engine/RetryBackoff.kt",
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

    /** 失败后必须把受理键置成哨兵，否则下次同 URI 直接早退，永不恢复。 */
    @Test
    fun stylePhotoFailureReArmsRequest() {
        val b = body(world(), "ensureStylePhoto")
        assertTrue("取到 ensureStylePhoto", b.isNotEmpty())
        assertTrue("失败必须置重试哨兵", b.contains("stylePhotoUri = RETRY_PENDING"))
        assertTrue("失败必须记下次重试时刻", b.contains("stylePhotoRetryAt ="))
        assertTrue("必须走共用退避件", b.contains("RetryBackoff.delayMs("))
        assertTrue("必须留退避窗口门", b.contains("< stylePhotoRetryAt"))
        assertTrue("退避门必须在解码之前", b.indexOf("< stylePhotoRetryAt") < b.indexOf("decodeUserPhoto("))
        assertTrue("配置变化必须清失败计数", b.contains("stylePhotoFails = 0"))
        assertTrue("成功必须复位计数", b.contains("stylePhotoRetryAt = 0L"))
    }

    /** 相框照片同一类缺陷，同样要可恢复。 */
    @Test
    fun framePhotoFailureReArmsRequest() {
        val b = body(world(), "ensureFramePhoto")
        assertTrue("取到 ensureFramePhoto", b.isNotEmpty())
        assertTrue("失败必须置重试哨兵", b.contains("framePhotoUri = RETRY_PENDING"))
        assertTrue("必须走共用退避件", b.contains("RetryBackoff.delayMs("))
        assertTrue("必须留退避窗口门", b.contains("< framePhotoRetryAt"))
        assertTrue("退避门必须在解码之前", b.indexOf("< framePhotoRetryAt") < b.indexOf("decodeUserPhoto("))
    }

    /** 哨兵不能是空串：空串会落到「未选照片」分支把位图清掉。 */
    @Test
    fun retrySentinelIsNotEmptyString() {
        val s = world()
        assertTrue("必须有哨兵常量", s.contains("RETRY_PENDING"))
        assertTrue("哨兵必须带不可见前缀，避免与真实 URI 撞", s.contains("RETRY_PENDING = \"\\u0000retry\""))
    }

    /** 失败必须真的从解码件回报，否则调用方拿不到失败。 */
    @Test
    fun decodeFailureReportsToCaller() {
        val b = body(world(), "decodeUserPhoto")
        assertTrue("取到 decodeUserPhoto", b.isNotEmpty())
        assertEquals("异常与空位图两条失败路径都要回报", 2, Regex("""\bonFail\(\)""").findAll(b).count())
    }

    /** 退避守卫不得写成裸 return：静默 return 定位不了「为什么一直没重试」。 */
    @Test
    fun retryWaitGuardIsDiagnosable() {
        val s = world()
        for (name in listOf("ensureStylePhoto", "ensureFramePhoto")) {
            val b = body(s, name)
            assertTrue("取到 $name", b.isNotEmpty())
            assertFalse("$name 退避守卫不得裸 return", b.contains("PhotoRetryAt) return"))
        }
        assertTrue("用户照片退避等待要记", s.contains("world-stylephoto-wait"))
        assertTrue("相框照片退避等待要记", s.contains("world-framephoto-wait"))
    }

    /** 失败必须留诊断，且区分于普通 fail（可看出在退避重试）。 */
    @Test
    fun retryIsDiagnosable() {
        val s = world()
        assertTrue("用户照片重试要记", s.contains("world-stylephoto-retry"))
        assertTrue("相框照片重试要记", s.contains("world-framephoto-retry"))
    }

    /** 热重载必须清退避状态，否则新一代吃上一代的失败计数。 */
    @Test
    fun backoffStateClearedOnHotReload() {
        val s = world()
        val styleReset = "releaseStylePhoto()\n        stylePhotoUri = \"\"\n        stylePhotoOrigin = \"\"\n" +
            "        stylePhotoFails = 0\n        stylePhotoRetryAt = 0L"
        val frameReset = "releaseFramePhoto()\n        framePhotoUri = \"\"\n        framePhotoOrigin = \"\"\n" +
            "        framePhotoFails = 0\n        framePhotoRetryAt = 0L"
        assertTrue("重载必须整块清用户照片退避状态", s.contains(styleReset))
        assertTrue("重载必须整块清相框照片退避状态", s.contains(frameReset))
    }

    /** 退避件必须纯 JVM。 */
    @Test
    fun backoffIsPureJvm() {
        assertFalse("不得依赖 android", backoff().contains("android."))
    }
}
