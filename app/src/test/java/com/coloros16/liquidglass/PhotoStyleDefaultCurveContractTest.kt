package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.CubicBezierEasing
import com.coloros16.liquidglass.engine.PhotoStyle
import com.coloros16.liquidglass.engine.PhotoStyleMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * 照片类未挂补间的通道走参考实现的缺省插值器 AccelerateDecelerate（余弦式先加速后减速）。
 * 旧实现用三次贝塞尔 (0.42,0,0.58,1) 近似，同一点差约 2%，用阳性对照钉住两者可区分。
 */
class PhotoStyleDefaultCurveContractTest {

    private val aspect = 2.2f
    private val anchorX = 0.5f
    private val anchorY = 0.435f

    private fun platformCurve(t: Float): Float =
        ((cos((t.coerceIn(0f, 1f) + 1f) * PI) / 2.0) + 0.5).toFloat()

    private fun oldApproximation(t: Float): Float =
        CubicBezierEasing(0.42f, 0f, 0.58f, 1f).map(t)

    /** 按「150ms 停顿 + 缺省轨 400ms」反解 t，取该轨进度 q 处的采样。 */
    private fun sampleAt(styleId: Int, edge: TransitionEdge, q: Float): PhotoStyleMotion.Values {
        val style = PhotoStyleMotion.byId(styleId)!!
        val duration = PhotoStyleMotion.durationMs(style, edge).toFloat()
        val t = (PhotoStyle.OPEN_DELAY_MS + 400f * q) / duration
        val out = PhotoStyleMotion.Values()
        PhotoStyleMotion.sample(style, edge, t, aspect, anchorX, anchorY, out)
        return out
    }

    @Test
    fun defaultPhotoAlphaUsesPlatformCurve() {
        val q = 0.25f
        val expected = 1f - platformCurve(q)
        for (id in 1..5) {
            val out = sampleAt(id, TransitionEdge.AOD_TO_HOME, q)
            assertEquals("style=$id", expected, out.v[PhotoStyle.SLOT_PHOTO_ALPHA], 1e-3f)
        }
    }

    @Test
    fun defaultContentScaleUsesPlatformCurve() {
        val q = 0.25f
        val style = PhotoStyleMotion.byId(1)!!
        val from = style.content
        val to = aspect / PhotoStyle.EXPANDED_SCALE
        val out = sampleAt(1, TransitionEdge.AOD_TO_LOCK, q)
        assertEquals(from + (to - from) * platformCurve(q), out.v[PhotoStyle.SLOT_CONTENT], 1e-3f)
    }

    @Test
    fun platformCurveDiffersFromOldApproximation() {
        val q = 0.25f
        assertTrue(
            "两条曲线在 q=0.25 必须可区分",
            abs(platformCurve(q) - oldApproximation(q)) > 0.01f,
        )
        val out = sampleAt(2, TransitionEdge.AOD_TO_HOME, q)
        val oldAlpha = 1f - oldApproximation(q)
        assertTrue(
            "引擎不得再走旧贝塞尔近似",
            abs(out.v[PhotoStyle.SLOT_PHOTO_ALPHA] - oldAlpha) > 0.01f,
        )
    }
}
