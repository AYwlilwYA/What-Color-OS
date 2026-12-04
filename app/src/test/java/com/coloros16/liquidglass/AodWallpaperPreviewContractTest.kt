package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ContentAnchor
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.ui.aod.AodForm
import com.coloros16.liquidglass.ui.aod.AodSceneCatalog
import com.coloros16.liquidglass.ui.aod.AodStyleCatalog
import com.coloros16.liquidglass.ui.aod.AodTransition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 跟随壁纸（aod.wallpaper）契约：样式声明、场景契约、预览月面与 hook 世界层同源。
 */
class AodWallpaperPreviewContractTest {

    private fun src(relative: String): String =
        File("src/main/kotlin/com/coloros16/liquidglass/$relative").readText()

    private fun body(text: String, fn: String): String {
        val start = Regex("""^\s*(override |internal |private )*fun $fn\b""", RegexOption.MULTILINE)
            .find(text)?.range?.first ?: error("取不到 $fn")
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(from, i + 1)
                }
            }
            i++
        }
        error("$fn 括号不闭合")
    }

    @Test
    fun styleDeclaresPartialMaskWithWallpaperLabel() {
        val style = AodStyleCatalog.find(AodStyleCatalog.ID_WALLPAPER)
        assertEquals(AodStyleCatalog.ID_WALLPAPER, style.id)
        assertEquals(AodForm.PARTIAL, style.form)
        assertEquals(AodTransition.MASK, style.transition)
        assertEquals(0xFF9AA8C0.toInt(), style.accent)
        assertTrue("非全景形态要自绘不透明底", style.paintsOpaqueBase)
    }

    @Test
    fun sceneSpecCarriesMoonAndSailClockAnchors() {
        val spec = AodSceneCatalog.forStyle(AodStyleCatalog.ID_WALLPAPER)
        assertNotNull(spec)
        requireNotNull(spec)
        assertEquals("aod.scene.wallpaper", spec.contract.id)
        assertTrue(spec.moon)
        assertFalse(spec.lens)
        assertNull(spec.photo)
        val aod = spec.clockAnchors.getValue(SceneState.AOD)
        assertEquals(0.50f, aod.centerX, 1e-6f)
        assertEquals(0.435f, aod.centerY, 1e-6f)
        assertEquals(1f, aod.scale, 1e-6f)
        val home = spec.clockAnchors.getValue(SceneState.HOME)
        assertEquals(0.42f, home.centerX, 1e-6f)
        assertEquals(0.105f, home.centerY, 1e-6f)
        assertEquals(0f, home.alpha, 1e-6f)
        assertEquals(ContentAnchor(0.50f, 0.435f), spec.contentAnchor)
    }

    @Test
    fun durationFallsBackToSystemSceneTable() {
        for (edge in TransitionEdge.values()) {
            assertEquals(
                "$edge 无样式专属时长时按系统三态表",
                SystemSceneMotion.durationOf(edge),
                AodSceneCatalog.durationOf(AodStyleCatalog.ID_WALLPAPER, edge),
            )
        }
        val settings = EffectSettings.parse("")
        assertEquals(
            SystemSceneMotion.SYSTEM_UNLOCK_MS,
            AodSceneCatalog.previewDurationOf(
                AodStyleCatalog.ID_WALLPAPER, TransitionEdge.LOCK_TO_HOME, settings,
            ),
        )
    }

    @Test
    fun previewDispatchesMoonBranchBeforeGenericSky() {
        val view = src("ui/aod/AodPreviewView.kt")
        assertTrue("场景分派必须认 moon 标志", view.contains("if (spec.moon) {"))
        assertTrue("moon 分支进独立绘制", view.contains("drawMoonScene(canvas, w, h)"))
        val sceneWorld = body(view, "drawSceneWorld")
        val moonAt = sceneWorld.indexOf("if (spec.moon)")
        val photoAt = sceneWorld.indexOf("if (spec.photo != null)")
        assertTrue("moon 分支要在通用天空路径之前", moonAt in 0 until photoAt)
    }

    @Test
    fun previewMoonUsesHookTruth() {
        val draw = body(src("ui/aod/AodPreviewView.kt"), "drawMoonScene")
        assertTrue("黑底与 hook 一致", draw.contains("fill.color = Color.BLACK"))
        assertTrue(
            "息屏机位取 AOD_REST_PHASE",
            draw.contains("MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE]"),
        )
        assertTrue(draw.contains("MoonSceneCamera.MOON_Z"))
        assertTrue(draw.contains("MoonSceneCamera.MOON_RADIUS"))
        assertTrue(draw.contains("MoonSceneCamera.FOV_AOD"))
        assertTrue(
            "自转取引擎真值",
            draw.contains("MoonSceneLanding.moonRotation(MoonSceneCamera.START_MOON_EULER, moonRot)"),
        )
        assertTrue(
            "光照取月相真值",
            draw.contains("MoonScenePhrase.phaseLightDirection(LunarDate.dayOf(today), moonLight)"),
        )
        assertTrue("环境光与 hook 同值", draw.contains("MOON_AMBIENT"))
        assertTrue("贴图未就绪时仍保留黑底", draw.contains("val texture = renderer.hasTexture()"))
        assertTrue("月面只随 aodAlpha 出现", draw.contains("if (aodLayerAlpha > 0.002f)"))
    }

    @Test
    fun ambientMatchesHookWorldLayer() {
        val preview = src("ui/aod/AodPreviewView.kt")
        val hook = src("hook/aod/AodWorldLayer.kt")
        assertTrue("预览环境光常量", preview.contains("const val MOON_AMBIENT = 0.055f"))
        assertTrue("hook 环境光常量", hook.contains("private const val MOON_AMBIENT = 0.055f"))
        assertTrue(
            "hook 仍以 AOD_REST_PHASE 定位",
            hook.contains("MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE]"),
        )
    }
}
