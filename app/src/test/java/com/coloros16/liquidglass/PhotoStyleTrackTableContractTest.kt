package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.PhotoStyleMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 照片类五款样式的逐通道补间表契约：四转场 × 八槽位的时长、延迟与曲线必须与真值表逐项相等。
 *
 * 未挂补间的槽位必须为空。
 */
class PhotoStyleTrackTableContractTest {

    private class Spec(
        val durationMs: Long,
        val delayMs: Long,
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
    )

    private fun t(duration: Long, delay: Long, x1: Float, y1: Float, x2: Float, y2: Float) =
        Spec(duration, delay, x1, y1, x2, y2)

    private fun table(id: Int, tr: Int): Array<Spec?> {
        val open = tr == 0 || tr == 2
        val out = arrayOfNulls<Spec>(8)
        fun set(spec: Spec, vararg slots: Int) {
            for (slot in slots) out[slot] = spec
        }
        when (id) {
            1 -> {
                set(if (open) t(517, 50, .28f, 0f, .33f, 1f) else t(450, 0, .28f, 0f, .33f, 1f), 2, 4, 5)
                set(if (open) t(167, 0, .33f, 0f, .67f, 1f) else t(450, 0, .28f, 0f, .33f, 1f), 1)
            }

            2 -> {
                set(if (open) t(367, 0, .32f, .01f, .1f, 1f) else t(467, 176, .32f, .01f, .1f, 1f), 4, 5)
                set(if (open) t(367, 0, .32f, .03f, .1f, .99f) else t(567, 176, .32f, -.04f, .1f, 1.01f), 2)
                set(
                    if (open) t(if (tr == 0) 533 else 553, 0, .37f, .01f, .34f, 1f)
                    else t(600, 0, .33f, 0f, .67f, 1f),
                    0, 3,
                )
            }

            3 -> {
                set(if (open) t(250, 133, .06f, .12f, .25f, 1f) else t(433, 200, .25f, 0f, .25f, 1f), 4, 5)
                set(if (open) t(267, 133, .06f, .12f, .25f, 1f) else t(533, 200, .25f, 0f, .25f, 1f), 2)
                set(if (open) t(717, 0, .17f, 0f, .25f, 1f) else t(667, 0, .33f, 0f, .67f, 1f), 3)
                set(if (open) t(717, 0, .25f, 0f, .25f, 1f) else t(667, 0, .33f, 0f, .67f, 1f), 0)
            }

            4 -> {
                set(if (open) t(483, 0, .25f, 0f, .25f, 1f) else t(433, 217, .14f, 0f, .33f, .95f), 4, 5)
                set(if (open) t(483, 0, .25f, 0f, .25f, 1f) else t(467, 217, .14f, 0f, .67f, 1f), 2)
                set(t(if (open) 750 else 667, 0, .25f, 0f, .25f, 1f), 0, 3)
            }

            5 -> {
                set(if (open) t(450, 383, .25f, 0f, .25f, 1f) else t(433, 267, .14f, 0f, .1f, 1f), 4, 5)
                set(if (open) t(517, 317, .25f, 0f, .25f, 1f) else t(533, 267, .14f, 0f, .1f, 1f), 2)
                set(t(600, if (open) 350 else 0, .25f, 0f, .25f, 1f), 0, 3)
            }
        }
        return out
    }

    @Test
    fun trackTableMatchesReference() {
        for (id in 1..5) {
            val style = PhotoStyleMotion.byId(id)!!
            for (tr in 0..3) {
                val expect = table(id, tr)
                for (slot in 0..7) {
                    val tag = "style=$id tr=$tr slot=$slot"
                    val spec = style.track(tr, slot)
                    val reference = expect[slot]
                    if (reference == null) {
                        assertNull(tag, spec)
                        continue
                    }
                    requireNotNull(spec) { tag }
                    assertEquals("$tag duration", reference.durationMs, spec.durationMs)
                    assertEquals("$tag delay", reference.delayMs, spec.delayMs)
                    for (step in 1 until 20) {
                        val u = step / 20f
                        assertEquals("$tag curve@$u", referenceCurve(reference, u), spec.easing.map(u), 2e-3f)
                    }
                }
            }
        }
    }

    @Test
    fun closedTransitionsCarryNoTrackTable() {
        for (id in 1..5) {
            val style = PhotoStyleMotion.byId(id)!!
            for (tr in 4..5) {
                for (slot in 0..7) {
                    assertNull("style=$id tr=$tr slot=$slot", style.track(tr, slot))
                }
            }
        }
    }

    private fun referenceCurve(spec: Spec, x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        var lo = 0f
        var hi = 1f
        repeat(40) {
            val mid = (lo + hi) * 0.5f
            if (bezier(mid, spec.x1, spec.x2) < x) lo = mid else hi = mid
        }
        return bezier((lo + hi) * 0.5f, spec.y1, spec.y2)
    }

    private fun bezier(u: Float, p1: Float, p2: Float): Float {
        val inv = 1f - u
        return 3f * inv * inv * u * p1 + 3f * inv * u * u * p2 + u * u * u
    }
}
