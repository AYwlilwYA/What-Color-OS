package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.CubicBezierEasing
import com.coloros16.liquidglass.engine.Easing
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos

/**
 * 启航镜片逐帧对齐：把参考实现的六条边轨道表（毫秒 / 曲线 / 延迟）照抄进来，
 * 逐通道在 21 个时间点与 [SailLensMotion.sample] 对拍。
 * 旋转角与自转门两条通道不在此表内，由 [spinChannelsKeepDocumentedDeviation] 单独断言。
 */
class AliveLensTrackParityContractTest {

    private val ease = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)
    private val expand = CubicBezierEasing(0.13f, 0.04f, 0f, 1f)
    private val collapse = CubicBezierEasing(0.37f, 0.04f, 0.04f, 1f)
    private val distort = CubicBezierEasing(0f, 0.5f, 0f, 1f)
    private val blurOut = CubicBezierEasing(0.17f, 0f, 0.83f, 1f)
    private val easeIn = CubicBezierEasing(0f, 0f, 0f, 1f)
    private val decorCurve = CubicBezierEasing(0.37f, 0.02f, 0.04f, 1f)
    private val rotate = CubicBezierEasing(0.17f, 0f, 0.67f, 1f)
    private val accelDecel = Easing { t ->
        ((cos((t.coerceIn(0f, 1f) + 1f) * PI) / 2.0) + 0.5).toFloat()
    }

    private val aodX = 0.5f
    private val aodY = 0.435f
    private val expanded = 1.24f

    private class Track(val ms: Float, val curve: Easing, val delayMs: Float = 0f)

    private class Channel(
        val name: String,
        val track: Track,
        val read: (SailLensMotion.Pose) -> Float,
    )

    private fun channels(edge: TransitionEdge): List<Channel> = when (edge) {
        TransitionEdge.AOD_TO_LOCK -> listOf(
            Channel("blur", Track(183f, ease)) { it.blur },
            Channel("decorAlpha", Track(33f, ease)) { it.decorAlpha },
            Channel("scale", Track(950f, expand)) { it.scale },
            Channel("centerX", Track(950f, expand)) { it.centerX },
            Channel("centerY", Track(950f, expand)) { it.centerY },
            Channel("distortion", Track(800f, distort)) { it.distortion },
            Channel("decorAngleDeg", Track(1000f, accelDecel)) { it.decorAngleDeg },
            Channel("ripple", Track(950f, ease)) { it.ripple },
        )

        TransitionEdge.AOD_TO_HOME -> listOf(
            Channel("blur", Track(183f, ease)) { it.blur },
            Channel("decorAlpha", Track(33f, ease)) { it.decorAlpha },
            Channel("scale", Track(1000f, easeIn)) { it.scale },
            Channel("centerX", Track(1000f, easeIn)) { it.centerX },
            Channel("centerY", Track(1000f, easeIn)) { it.centerY },
            Channel("distortion", Track(900f, distort)) { it.distortion },
            Channel("decorAngleDeg", Track(1000f, accelDecel)) { it.decorAngleDeg },
            Channel("ripple", Track(1000f, ease)) { it.ripple },
        )

        TransitionEdge.LOCK_TO_AOD -> listOf(
            Channel("blur", Track(650f, blurOut)) { it.blur },
            Channel("decorAlpha", Track(650f, ease)) { it.decorAlpha },
            Channel("scale", Track(650f, collapse)) { it.scale },
            Channel("centerX", Track(650f, collapse)) { it.centerX },
            Channel("centerY", Track(650f, collapse)) { it.centerY },
            Channel("distortion", Track(650f, ease)) { it.distortion },
            Channel("decorAngleDeg", Track(650f, decorCurve)) { it.decorAngleDeg },
            Channel("ripple", Track(0f, ease, delayMs = 650f)) { it.ripple },
        )

        TransitionEdge.HOME_TO_AOD -> listOf(
            Channel("blur", Track(650f, blurOut)) { it.blur },
            Channel("decorAlpha", Track(650f, ease)) { it.decorAlpha },
            Channel("scale", Track(650f, collapse)) { it.scale },
            Channel("centerX", Track(650f, collapse)) { it.centerX },
            Channel("centerY", Track(650f, collapse)) { it.centerY },
            Channel("distortion", Track(650f, ease)) { it.distortion },
            Channel("decorAngleDeg", Track(650f, decorCurve)) { it.decorAngleDeg },
            Channel("ripple", Track(0f, ease, delayMs = 650f)) { it.ripple },
        )

        TransitionEdge.LOCK_TO_HOME -> listOf(
            Channel("blur", Track(3840f, ease)) { it.blur },
            Channel("scale", Track(650f, expand)) { it.scale },
            Channel("centerX", Track(650f, expand)) { it.centerX },
            Channel("centerY", Track(650f, expand)) { it.centerY },
            Channel("distortion", Track(600f, distort)) { it.distortion },
            Channel("decorAlpha", Track(1000f, accelDecel)) { it.decorAlpha },
            Channel("decorAngleDeg", Track(1000f, accelDecel)) { it.decorAngleDeg },
            Channel("ripple", Track(650f, ease)) { it.ripple },
            Channel("angleDeg", Track(24f, rotate)) { it.angleDeg },
        )

        TransitionEdge.HOME_TO_LOCK -> listOf(
            Channel("blur", Track(0f, ease)) { it.blur },
            Channel("scale", Track(1000f, accelDecel)) { it.scale },
            Channel("centerX", Track(1000f, accelDecel)) { it.centerX },
            Channel("centerY", Track(1000f, accelDecel)) { it.centerY },
            Channel("distortion", Track(1000f, accelDecel)) { it.distortion },
            Channel("decorAlpha", Track(1000f, accelDecel)) { it.decorAlpha },
            Channel("decorAngleDeg", Track(1000f, accelDecel)) { it.decorAngleDeg },
            Channel("ripple", Track(1000f, accelDecel)) { it.ripple },
            Channel("angleDeg", Track(24f, rotate)) { it.angleDeg },
        )
    }

    private fun expected(edgeMs: Float, p: Float, from: Float, to: Float, tr: Track): Float {
        val atMs = p * edgeMs
        val k = if (tr.ms <= 0f) {
            if (atMs >= tr.delayMs) 1f else 0f
        } else {
            tr.curve.map(((atMs - tr.delayMs) / tr.ms).coerceIn(0f, 1f))
        }
        return from + (to - from) * k
    }

    @Test
    fun lensTracksMatchReferenceAtEverySampledFrame() {
        val pose = SailLensMotion.Pose()
        val from = SailLensMotion.Pose()
        val to = SailLensMotion.Pose()
        for (edge in TransitionEdge.values()) {
            val edgeMs = SailLensMotion.durationMs(edge).toFloat()
            SailLensMotion.sampleStatic(edge.from, aodX, aodY, expanded, from)
            SailLensMotion.sampleStatic(edge.to, aodX, aodY, expanded, to)
            for (i in 0..20) {
                val p = i / 20f
                SailLensMotion.sample(edge, p, aodX, aodY, expanded, pose, spinDeg = -360f)
                for (ch in channels(edge)) {
                    assertEquals(
                        "edge=$edge ch=${ch.name} p=$p",
                        expected(edgeMs, p, ch.read(from), ch.read(to), ch.track),
                        ch.read(pose),
                        1e-3f,
                    )
                }
            }
        }
    }

    @Test
    fun engineEdgeDurationEqualsReferenceLongestTrack() {
        for (edge in listOf(
            TransitionEdge.AOD_TO_LOCK,
            TransitionEdge.LOCK_TO_AOD,
            TransitionEdge.AOD_TO_HOME,
            TransitionEdge.HOME_TO_AOD,
            TransitionEdge.LOCK_TO_HOME,
        )) {
            val longest = channels(edge).maxOf { it.track.ms + it.track.delayMs }
            assertEquals("edge=$edge", longest, SailLensMotion.durationMs(edge).toFloat(), 1e-3f)
        }
        assertEquals(
            SystemSceneMotion.HOME_TO_LOCK_MS,
            SailLensMotion.durationMs(TransitionEdge.HOME_TO_LOCK),
        )
    }

    @Test
    fun homeToLockClearsLensBlurImmediately() {
        val pose = SailLensMotion.Pose()
        for (i in 0..10) {
            SailLensMotion.sample(TransitionEdge.HOME_TO_LOCK, i / 10f, aodX, aodY, expanded, pose)
            assertEquals("p=${i / 10f}", 0f, pose.blur, 1e-4f)
        }
    }

    @Test
    fun spinChannelsKeepDocumentedDeviation() {
        val pose = SailLensMotion.Pose()
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.AOD_TO_HOME)) {
            for (i in 0..10) {
                SailLensMotion.sample(edge, i / 10f, aodX, aodY, expanded, pose, spinDeg = -137f)
                assertEquals("edge=$edge", -137f, pose.angleDeg, 1e-3f)
                assertEquals("edge=$edge", 1f, pose.spinSpeed, 1e-3f)
            }
        }
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            for (i in 0..10) {
                SailLensMotion.sample(edge, i / 10f, aodX, aodY, expanded, pose, spinDeg = -212f)
                assertEquals("edge=$edge", -212f, pose.angleDeg, 1e-3f)
                assertEquals("edge=$edge", 0f, pose.spinSpeed, 1e-3f)
            }
        }
    }
}
