package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneHandoff
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.AodBodyScene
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
    fun styleDeclaresFullFormWithWallpaperLabel() {
        val style = AodStyleCatalog.find(AodStyleCatalog.ID_WALLPAPER)
        assertEquals(AodStyleCatalog.ID_WALLPAPER, style.id)
        assertEquals(AodForm.FULL, style.form)
        assertEquals(AodTransition.MASK, style.transition)
        assertEquals(0xFF9AA8C0.toInt(), style.accent)
        assertFalse("全景形态以调暗壁纸作整屏底，不自绘不透明底", style.paintsOpaqueBase)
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
        assertTrue(draw.contains("fill.color = Color.BLACK"))
        assertTrue(draw.contains("MoonSceneHandoff.preview("))
        assertTrue(draw.contains("MoonScenePhrase.phaseLightDirection(LunarDate.dayOf(today), moonLight)"))
        assertTrue(draw.contains("aodLayerAlpha > 0.002f && aodFollowsHomeWallpaper()"))
        val frame = MoonSceneHandoff.Sample()
        val light = floatArrayOf(0f, 0f, -1f)
        MoonSceneHandoff.preview(SceneState.AOD, null, 0f, 0, 0, light, frame)
        assertEquals(MoonSceneCamera.MOON_AOD_Y[MoonSceneCamera.AOD_REST_PHASE], frame.pose.pos[1], 0f)
        assertEquals(MoonSceneCamera.MOON_Z, frame.pose.pos[2], 0f)
        assertEquals(MoonSceneCamera.FOV_AOD, frame.fovDeg, 0f)
        assertTrue(MoonSceneCamera.START_MOON_EULER.contentEquals(frame.pose.euler))
        assertTrue(light.contentEquals(frame.pose.light))
    }

    @Test
    fun previewBodyFollowsSceneKind() {
        val view = src("ui/aod/AodPreviewView.kt")
        val draw = body(view, "drawMoonScene")
        val painter = src("ui/aod/SuperScenePainter.kt")
        assertTrue(draw.contains("val sceneSource = superScene ?: scene3dKind()"))
        assertTrue(draw.contains("AodBodyScene.bodyOf(sceneSource) ?: sceneSource"))
        assertTrue(painter.contains("AodBodyScene.radiusOf(kind)"))
        assertTrue(painter.contains("AodBodyAssets.albedoOf(kind)"))
        assertTrue(painter.contains("AodBodyAssets.normalOf(kind)"))
        assertTrue(painter.contains("art.draw("))
        assertTrue(view.contains("Prefs.KEY_WALLPAPER_3D_SCENE"))
    }

    @Test
    fun ambientMatchesHookWorldLayer() {
        assertTrue(src("ui/aod/AodPreviewView.kt").contains("SuperScenePainter(context)"))
        assertTrue(src("hook/aod/AodWorldLayer.kt").contains("SuperScenePainter(assetContext(ctx))"))
        assertTrue(src("ui/aod/SuperScenePainter.kt").contains("kind.ambient"))
        assertEquals(0.22f, Scene3DKind.MOON.ambient, 0f)
    }

    @Test
    fun superStylesRouteToFixedFullScenes() {
        val ids = AodStyleCatalog.superStyles.map { it.id }
        assertEquals(6, ids.distinct().size)
        assertNull(Scene3DKind.fromStyle("scene3d."))
        assertNull(Scene3DKind.fromStyle(AodStyleCatalog.ID_HANDPAINT))
        for (kind in Scene3DKind.values().filter { it != Scene3DKind.CURVE }) {
            assertTrue(kind.styleId in ids)
            val style = AodStyleCatalog.find(kind.styleId)
            assertEquals(AodForm.FULL, style.form)
            assertEquals(AodTransition.SCENE, style.transition)
            val spec = requireNotNull(AodSceneCatalog.forStyle(style.id))
            assertTrue(spec.moon)
            assertEquals(kind, spec.superScene)
            assertTrue(requireNotNull(spec.clockAnchors[SceneState.AOD]).centerY < 0.32f)
        }
    }

    @Test
    fun softwareCanvasProjectsVisibleHemisphere() {
        val globe = com.coloros16.liquidglass.engine.AodSphereMesh(1024, 512)
        val rotation = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        globe.project(1080f, 2376f, floatArrayOf(0f, 0f, 1.2f), 1f, 18f,
            rotation, floatArrayOf(0f, 0f, -1f), .22f, 1f)
        val mesh = globe.mesh
        assertTrue(mesh.count in 1..mesh.indices.size)
        assertTrue(mesh.xy.all { it.isFinite() })
        val visible = mesh.indices.take(mesh.count).map { it.toInt() }.distinct()
        assertTrue(visible.all { it in mesh.colors.indices })
        assertTrue(visible.all { globe.uv[it * 2] in 0f..512f })
        assertTrue(visible.any { mesh.colors[it] == -1 })
        assertTrue(visible.any { (mesh.colors[it] and 255) < 100 })
    }

    @Test
    fun superWallpaperKeepsLowerRowsBelowThePlanet() {
        val solver = com.coloros16.liquidglass.engine.edit.EditLayoutSolver
        val grid = com.coloros16.liquidglass.engine.edit.EditLayoutSolver.Grid()
        for ((w, h) in listOf(1080f to 2376f, 1440f to 3168f, 1080f to 2400f)) {
            assertEquals(0.30f, solver.widgetGridTop(w, h, false), 0f)
            grid.solve(w, h, solver.widgetGridTop(w, h, true))
            assertTrue(grid.originY + 2 * grid.cellPx >= h * .68f)
            assertTrue(grid.originY + 4 * grid.cellPx <= h * .91f)
        }
    }

    @Test
    fun ringAndGeometryFitPortraitAndLandscape() {
        val out = FloatArray(4)
        for (kind in listOf(Scene3DKind.SATURN, Scene3DKind.GEOMETRY)) {
            for (aspect in listOf(0.45f, 1f, 2.2f)) {
                for (fov in listOf(10f, 15f, 18f)) {
                    AodBodyScene.frame(kind, floatArrayOf(8f, -8f, -20f), fov, aspect, 0.5f, out)
                    val half = (out[2] - MoonSceneCamera.CAMERA_Z) * kotlin.math.tan(Math.toRadians(fov * 0.5))
                    assertEquals(kind.fitFrac.toDouble(), kind.fitExtent * kind.radius / (aspect * half), 1e-5)
                    assertTrue(kotlin.math.abs(out[0]) / (half * aspect) < 0.501)
                    assertTrue(kotlin.math.abs(out[1]) / half < 0.501)
                    assertEquals(0.5f, out[3], 0f)
                }
            }
        }
    }
}
