package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 镜片 cover 采样宽高比契约：两侧必须同为 width/height。
 *
 * AodBitmap.cover 的目标宽按 targetHeight * aspect 算，语义是 width/height。
 * hook 侧曾传 height/width，把竖屏照片裁成横条铺回竖屏，镜片内部被折成同心环、边缘高光丢失。
 */
class LensCoverAspectContractTest {

    private fun world(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodWorldLayer.kt",
    ).readText()

    private val preview: String =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()

    private fun cover(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodBitmap.kt",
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

    /** 判定基准：cover 的目标宽 = 目标高 × aspect。 */
    @Test
    fun coverTreatsAspectAsWidthOverHeight() {
        val b = body(cover(), "cover")
        assertTrue("取到 cover", b.isNotEmpty())
        assertTrue("目标宽必须由 aspect 乘目标高得出", b.contains("targetHeight * aspect"))
    }

    /** hook 镜片底图必须按 width/height 传。 */
    @Test
    fun hookLensPassesWidthOverHeight() {
        val b = body(world(), "drawLens")
        assertTrue("取到 drawLens", b.isNotEmpty())
        assertTrue("必须按 width/height 算 cover 比", b.contains("val coverAspect = width / height"))
        assertTrue("必须把该比传给渲染器", b.contains("setSource(bmp, coverAspect)"))
        assertFalse("不得再把 height/width 当 cover 比", b.contains("height / width\n"))
    }

    /** 展开尺度仍按 height/width，两处语义不同不能合并。 */
    @Test
    fun expandedScaleStillUsesHeightOverWidth() {
        assertTrue(
            "展开尺度仍取高宽比",
            body(world(), "drawLens").contains("SailLensMotion.expandedScale(height / width)"),
        )
    }

    /** 照片类渲染器同一个 cover 件：hook 不得把 height/width 塞进去。 */
    @Test
    fun hookPhotoPassesWidthOverHeight() {
        val b = body(world(), "drawPhoto")
        assertTrue("取到 drawPhoto", b.isNotEmpty())
        assertTrue("照片 cover 必须按 width/height", b.contains("setSource(bmp, width / height, blurPx)"))
        assertTrue("引擎求值仍按 height/width", b.contains("val aspect = height / width"))
    }

    /** 阳性对照：预览按屏幕宽高比传，与 hook 同口径。 */
    @Test
    fun previewPassesSameAspect() {
        assertTrue("预览镜片必须用屏幕宽高比", preview.contains("setSource(lensSource(), PREVIEW_ASPECT)"))
        assertTrue("预览照片必须用屏幕宽高比", preview.contains("setSource(lensSource(), PREVIEW_ASPECT, photo.blur)"))
        val metrics = File(
            "src/main/kotlin/com/coloros16/liquidglass/engine/ScreenMetrics.kt",
        ).readText()
        assertTrue("屏幕宽高比必须是 width/height", metrics.contains("SCREEN_ASPECT = 9f / 19.5f"))
    }
}
