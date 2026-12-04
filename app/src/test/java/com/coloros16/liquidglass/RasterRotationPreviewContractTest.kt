package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 预览光栅跟随俯仰角：传感器只在光栅挂载期监听，进度进渲染参数与缓存键。 */
class RasterRotationPreviewContractTest {

    private val preview: String = File(
        "src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt",
    ).readText()

    private fun body(name: String): String {
        val at = preview.indexOf("fun $name(")
        if (at < 0) return ""
        var depth = 0
        var started = false
        val sb = StringBuilder()
        for (i in at until preview.length) {
            val c = preview[i]
            sb.append(c)
            if (c == '{') { depth++; started = true }
            if (c == '}') { depth--; if (started && depth == 0) break }
        }
        return sb.toString()
    }

    @Test
    fun gyroFeedsIntegratorMapperAndShaderProgress() {
        assertTrue(preview.contains("Sensor.TYPE_GYROSCOPE"))
        assertTrue(preview.contains("SensorManager.SENSOR_DELAY_GAME"))
        assertTrue(preview.contains("rasterIntegrator.onGyro(event.values, event.timestamp)"))
        assertTrue(preview.contains("rasterMapper.progress(rasterIntegrator.pitchDegrees())"))
        assertTrue(preview.contains("RasterRotationMotion.shaderProgress("))
    }

    @Test
    fun sensorOnlyFollowsLenticularWhileAttached() {
        assertTrue(body("syncRasterSensor").contains("lockSpecialEffect == EffectCatalog.LOCK_SP_LENTICULAR"))
        assertTrue(body("syncRasterSensor").contains("isAttachedToWindow"))
        assertTrue(body("syncRasterSensor").contains("rasterWindowVisible"))
        assertTrue(preview.contains("onWindowVisibilityChanged"))
        assertTrue(body("onAttachedToWindow").contains("syncRasterSensor()"))
        assertTrue(body("onDetachedFromWindow").contains("stopRasterSensor()"))
        assertTrue(preview.contains("unregisterListener(rasterGyroListener)"))
        val setter = preview.substringAfter("var lockSpecialEffect").substringBefore("var homeTransition")
        assertTrue(setter.contains("syncRasterSensor()"))
    }

    @Test
    fun rendererReceivesRotationAndCacheKeyCarriesIt() {
        assertTrue(preview.contains("progress = rasterP.mix"))
        assertTrue(preview.contains("alpha = rasterP.alpha"))
        assertTrue(preview.contains("progressA = rasterP.alpha"))
        assertTrue(preview.contains("direction = rasterP.direction"))
        assertTrue(preview.contains("|r=\${rasterP.mix}"))
        assertFalse(preview.contains("RasterEffectRenderer.render(base, tw, th, intensity, 0.5f)"))
    }

    @Test
    fun registrationHasDiagnostics() {
        assertTrue(preview.contains("\"raster-sensor on"))
        assertTrue(preview.contains("\"raster-sensor off\""))
        assertTrue(preview.contains("\"raster-sensor unavailable\""))
        assertTrue(preview.contains("\"raster-sensor mix="))
    }

    @Test
    fun noPollingLoop() {
        assertFalse(preview.contains("while (true)"))
        assertFalse(preview.contains("Thread.sleep"))
    }
}
