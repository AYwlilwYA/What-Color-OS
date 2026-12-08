package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.BackdropSourcePolicy
import com.coloros16.liquidglass.provider.AodPhotoChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 息屏照片跨进程通道契约：App 落自有文件 + provider 只读授权，hook 侧只认 content URI。
 * 关键不变量：URI 必须能过 `EffectSettings.parseId`（无 = / 换行）、路径只认白名单槽位、
 * provider 只对持 STATUS_BAR_SERVICE 的调用方开放。
 */
class AodPhotoChannelContractTest {

    private fun manifest(): String = File("src/main/AndroidManifest.xml").readText()

    private fun settings(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt").readText()

    private fun hookWorld(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt").readText()

    private fun provider(): String =
        File("src/main/kotlin/com/coloros16/liquidglass/provider/AodPhotoProvider.kt").readText()

    @Test
    fun uriSurvivesEffectSettingsParseId() {
        val uri = AodPhotoChannel.uriString(
            "com.coloros16.liquidglass", AodPhotoChannel.SLOT_STYLE, 1795541991000L,
        )
        assertNotNull(uri)
        assertTrue(uri!!.startsWith("content://com.coloros16.liquidglass.aodphoto/"))
        assertFalse("parseId 会拒绝 = / 换行，URI 里不能有", uri.contains("=") || uri.contains("\n") || uri.contains("\r"))
        assertTrue("URI 要能过 MAX_ID_LEN=512", uri.length <= 512)
    }

    @Test
    fun pathRoundTripsAndRejectsEverythingElse() {
        assertEquals(AodPhotoChannel.SLOT_STYLE, AodPhotoChannel.slotForPath("/style/1795541991000.jpg"))
        assertEquals(AodPhotoChannel.SLOT_FRAME, AodPhotoChannel.slotForPath("/frame/1.jpg"))
        assertNull(AodPhotoChannel.slotForPath("/style/abc.jpg"))
        assertNull(AodPhotoChannel.slotForPath("/style/1.png"))
        assertNull(AodPhotoChannel.slotForPath("/style/1.jpg/extra"))
        assertNull(AodPhotoChannel.slotForPath("/../1.jpg"))
        assertNull(AodPhotoChannel.slotForPath("/unknown/1.jpg"))
        assertNull(AodPhotoChannel.slotForPath(null))
        assertNull("未知槽位不生成 URI", AodPhotoChannel.uriString("com.coloros16.liquidglass", "other", 1L))
    }

    @Test
    fun manifestOpensProviderOnlyToStatusBarService() {
        val m = manifest()
        assertTrue("provider 类登记", m.contains("android:name=\".provider.AodPhotoProvider\""))
        assertTrue("authority 与通道同源", m.contains("android:authorities=\"\${applicationId}.aodphoto\""))
        assertTrue("外部可访问", m.contains("android:exported=\"true\""))
        assertTrue(
            "只对持 STATUS_BAR_SERVICE 的调用方开放",
            m.contains("android:readPermission=\"android.permission.STATUS_BAR_SERVICE\""),
        )
    }

    @Test
    fun providerServesWhitelistedSlotsReadOnly() {
        val p = provider()
        assertTrue("路径走槽位白名单", p.contains("AodPhotoChannel.slotForPath(uri.path)"))
        assertTrue("出图落在模块自己的文件", p.contains("AodPhotoChannel.fileFor(ctx, slot)"))
        assertTrue("只读打开", p.contains("ParcelFileDescriptor.MODE_READ_ONLY"))
        assertTrue("非读模式拒绝", p.contains("if (mode != \"r\") return null"))
        assertTrue("写操作固定 no-op", p.contains("): Uri? = null") && p.contains("): Int = 0"))
    }

    @Test
    fun pickerImportsThroughChannelAndKeepsSafFallback() {
        val s = settings()
        assertTrue("选图走通道落盘", s.contains("AodPhotoChannel.import(this, slot, uri)"))
        assertTrue("落盘失败保留原 SAF uri 行为", s.contains("channelUri ?: uri.toString()"))
        assertTrue("落盘后刷新预览", s.contains("display?.refresh()"))
        assertTrue("面板常开选图后刷新清单", s.contains("display?.refreshSettingsPanel()"))
        assertTrue("解码不占主线程", s.contains("name = \"aod-photo-import\""))
    }

    @Test
    fun hookSideStaysProviderAgnostic() {
        assertTrue("content scheme 在 hook 解码白名单里", BackdropSourcePolicy.schemeAllowed("content"))
        assertTrue("hook 侧按 content URI 解码", hookWorld().contains("decodeContentUri"))
        assertFalse("hook 不得重新依赖 SAF 持久凭证", hookWorld().contains("takePersistableUriPermission"))
    }
}
