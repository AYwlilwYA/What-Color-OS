package com.coloros16.liquidglass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 液态 Q 弹预览：按下冲量 → 逐帧推进 → 位移场进渲染 → 静止即停。 */
class LiquidSpringPreviewContractTest {

    private fun src(path: String): String = File(path).readText()

    private val preview = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt")
    private val math = src("src/main/kotlin/com/coloros16/liquidglass/engine/effect/LiquidEffectMath.kt")
    private val renderer = src("src/main/kotlin/com/coloros16/liquidglass/ui/aod/LiquidEffectRenderer.kt")
    private val lattice = src("src/main/kotlin/com/coloros16/liquidglass/engine/effect/SpringLattice.kt")

    @Test
    fun rendererAcceptsDisplacementField() {
        assertTrue(math.contains("fun interface Field"))
        assertTrue(math.contains("displacement: Field? = null"))
        assertTrue(math.contains("displacement.displacementAt(u, v, fieldOut)"))
        assertTrue(renderer.contains("displacement: LiquidEffectMath.Field? = null"))
        assertTrue(renderer.contains("displacement = displacement"))
        assertTrue(lattice.contains("fun displacementAt("))
    }

    @Test
    fun previewTouchesLatticeOnPress() {
        assertTrue(preview.contains("SpringLattice.TOUCH_IMPULSE_X"))
        assertTrue(preview.contains("lattice.touch(") && preview.contains("TOUCH_IMPULSE_X * speed"))
        assertTrue(preview.contains("lockSpecialEffect != EffectCatalog.LOCK_SP_LIQUID"))
        assertTrue(preview.contains("if (handleSpringTouch(event)) return true"))
    }

    @Test
    fun framesAdvanceUntilSettled() {
        assertTrue(preview.contains("lattice.step(dt.coerceIn(0f, 1f / 30f))"))
        assertTrue(preview.contains("lattice.maxAbsDisplacement() > SPRING_EPS"))
        assertTrue(preview.contains("Choreographer.getInstance().postFrameCallback(springTick)"))
        assertTrue(preview.contains("Choreographer.getInstance().removeFrameCallback(springTick)"))
        assertTrue(preview.contains("const val SPRING_EPS"))
    }

    @Test
    fun renderGetsSnapshotAndKeyChanges() {
        assertTrue(preview.contains("springField("))
        assertTrue(preview.contains("lattice.snapshot()"))
        assertTrue(preview.contains("LiquidEffectRenderer.warp(static, springField(lattice, static))"))
        assertTrue(preview.contains("\"\$identity|f=\$springFrame\""))
        assertTrue(preview.contains("private fun liquidFrame()"))
        assertTrue(preview.contains("liquidWarpBusy"))
        assertTrue(preview.contains("liquidWarpLayer?.recycle()"))
    }

    @Test
    fun previewTouchesTapRipple() {
        assertTrue(preview.contains("ensureSpringTapRipple().tap("))
        assertTrue(preview.contains("ripple?.step("))
        assertTrue(preview.contains("LiquidEffectMath.tapFieldWithNormals("))
        assertTrue(preview.contains("ensureSpringNormals("))
        assertTrue(preview.contains("SPRING_TAP_EPS"))
    }

    @Test
    fun noPollingLoop() {
        assertTrue(!preview.contains("while (true)"))
        assertTrue(!preview.contains("Thread.sleep"))
    }
}
