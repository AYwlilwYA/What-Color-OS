package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.wallpaper.WallpaperSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 3D 场景补齐四款：地球 / 火星 / 土星环 / 几何。
 *
 * 判据：场景 id 注册 → 驱动选择 → 渲染分支 → 贴图素材 → 设置页入口，五层同源。
 */
class Scene3DPlanetContractTest {

    private fun read(path: String): String = File(path).readText()

    @Test
    fun `场景表含四款新增且旧款不变`() {
        assertEquals("", Scene3DKind.CURVE.id)
        assertEquals("snowmountain", Scene3DKind.SNOW_MOUNTAIN.id)
        assertEquals("moon", Scene3DKind.MOON.id)
        assertEquals("earth", Scene3DKind.EARTH.id)
        assertEquals("mars", Scene3DKind.MARS.id)
        assertEquals("saturn", Scene3DKind.SATURN.id)
        assertEquals("geometry", Scene3DKind.GEOMETRY.id)
        for (kind in Scene3DKind.values()) {
            if (kind == Scene3DKind.CURVE) continue
            assertTrue("${kind.name} 必须有效", Scene3DKind.valid(kind.id))
        }
        assertFalse("空串不是场景", Scene3DKind.valid(""))
        assertFalse("未知 id 不是场景", Scene3DKind.valid("bogus"))
    }

    @Test
    fun `球体场景与雪山分支互斥`() {
        assertFalse("曲线不画主体", Scene3DKind.CURVE.isBody)
        assertFalse("雪山走山脊", Scene3DKind.SNOW_MOUNTAIN.isBody)
        for (kind in listOf(
            Scene3DKind.MOON, Scene3DKind.EARTH, Scene3DKind.MARS,
            Scene3DKind.SATURN, Scene3DKind.GEOMETRY,
        )) {
            assertTrue("${kind.name} 必须走主体绘制", kind.isBody)
        }
        assertTrue("月球有法线贴图", Scene3DKind.MOON.isTextured)
        assertTrue("地球走贴图", Scene3DKind.EARTH.isTextured)
        assertTrue("火星走贴图", Scene3DKind.MARS.isTextured)
        assertTrue("土星走贴图", Scene3DKind.SATURN.isTextured)
        assertFalse("几何是程序化网格", Scene3DKind.GEOMETRY.isTextured)
    }

    @Test
    fun `壁纸配置按 id 映射到场景种类`() {
        assertEquals(Scene3DKind.EARTH, WallpaperSettings.sceneKind(WallpaperSettings.SCENE_EARTH))
        assertEquals(Scene3DKind.MARS, WallpaperSettings.sceneKind(WallpaperSettings.SCENE_MARS))
        assertEquals(Scene3DKind.SATURN, WallpaperSettings.sceneKind(WallpaperSettings.SCENE_SATURN))
        assertEquals(Scene3DKind.GEOMETRY, WallpaperSettings.sceneKind(WallpaperSettings.SCENE_GEOMETRY))
        assertEquals(Scene3DKind.CURVE, WallpaperSettings.sceneKind(""))
        assertTrue(WallpaperSettings.isBodyScene(WallpaperSettings.SCENE_EARTH))
        assertTrue(WallpaperSettings.isBodyScene(WallpaperSettings.SCENE_GEOMETRY))
        assertFalse(WallpaperSettings.isBodyScene(WallpaperSettings.SCENE_SNOW_MOUNTAIN))
        assertFalse("行星不是月球", WallpaperSettings.isMoonScene(WallpaperSettings.SCENE_EARTH))
    }

    @Test
    fun `贴图素材在包内且为 webp`() {
        for (name in listOf(
            "earth_day.webp", "mars_day.webp", "saturn_day.webp", "saturn_ring.webp",
            "moon_albedo.webp", "moon_normal.webp",
        )) {
            val file = File("src/main/assets/wallpaper/$name")
            assertTrue("缺素材 $name", file.isFile)
            assertTrue("$name 不能是空文件", file.length() > 1000)
        }
    }

    @Test
    fun `渲染器按场景画球体与环带`() {
        val r = read("src/main/kotlin/com/coloros16/liquidglass/wallpaper/Gl3DSceneRenderer.kt")
        assertTrue("场景种类入口", r.contains("fun setSceneKind(kind: Scene3DKind)"))
        assertTrue("曲线模式重置种类", r.contains("sceneKind = Scene3DKind.CURVE"))
        assertTrue("行星分支", r.contains("sceneKind.isBody -> drawPlanet(elapsedSec)"))
        assertTrue("几何分支", r.contains("sceneKind == Scene3DKind.GEOMETRY -> drawGeometryBody(elapsedSec)"))
        assertTrue("贴图加载", r.contains("private fun loadSceneTextures()"))
        for (asset in listOf("earth_day.webp", "mars_day.webp", "saturn_day.webp", "saturn_ring.webp")) {
            assertTrue("缺资产引用 $asset", r.contains(asset))
        }
        assertTrue("土星环独立着色器", r.contains("RING_VS") && r.contains("RING_FS"))
        assertTrue("环带径向 UV", r.contains("putRingVertex("))
        assertTrue("土星环倾角", r.contains("SATURN_RING_TILT_DEG"))
        assertTrue("几何网格程序化", r.contains("private fun buildGeometryBody()"))
        assertTrue("几何金属色", r.contains("GEOMETRY_TINT"))
        assertTrue("行星跟随位姿光照", r.contains("sceneMoonLight,"))
        assertTrue("不另设固定光照", !r.contains("PLANET_LIGHT"))
        assertTrue("球体可换贴图", r.contains("albedoTex: Int = moonAlbedoTex"))
        assertTrue("释放贴图", r.contains("saturnRingTex = 0"))
    }

    @Test
    fun `土星与几何按主体取景推远`() {
        assertTrue("土星环需整体入画", Scene3DKind.SATURN.framed)
        assertTrue("几何需整体入画", Scene3DKind.GEOMETRY.framed)
        assertTrue("土星取景半径=环外径", Scene3DKind.SATURN.fitExtent == 2.3f)
        assertTrue("几何取景半径=圆环外径", Scene3DKind.GEOMETRY.fitExtent == 1.1f)
        for (kind in listOf(Scene3DKind.MOON, Scene3DKind.EARTH, Scene3DKind.MARS)) {
            assertFalse("${kind.name} 沿用落地贴脸机位", kind.framed)
        }
        val r = read("src/main/kotlin/com/coloros16/liquidglass/wallpaper/Gl3DSceneRenderer.kt")
        assertTrue("取景入口", r.contains("private fun frameBody(kind: Scene3DKind, pose: CameraPose)"))
        assertTrue("按 NDC 半径定距", r.contains("radius / (kind.fitFrac * halfTan * a)"))
        assertTrue("主体中心夹在画面中部", r.contains("BODY_FIT_CENTER_NDC"))
        assertTrue("推远有上限", r.contains("BODY_FIT_MAX_SCALE"))
        assertTrue("主体位置取取景结果", r.contains("bodyPos[0]"))
        assertTrue("环带跟随取景位置", r.contains("model.m[12] = bodyPos[0]"))
    }

    @Test
    fun `几何场景固定倾角慢速自转`() {
        val r = read("src/main/kotlin/com/coloros16/liquidglass/wallpaper/Gl3DSceneRenderer.kt")
        assertTrue("倾角常量", r.contains("GEOMETRY_TILT_X_DEG"))
        assertTrue("自转常量", r.contains("GEOMETRY_SPIN_DEG_PER_SEC"))
        val b = body(r, "drawGeometryBody")
        assertTrue("按时间自转", b.contains("elapsedSec * GEOMETRY_SPIN_DEG_PER_SEC"))
        assertTrue("用固定倾角", b.contains("geometryEuler[0] = GEOMETRY_TILT_X_DEG"))
        assertTrue("几何位置取取景结果", b.contains("model.m[12] = bodyPos[0]"))
    }

    @Test
    fun `服务按场景种类选驱动`() {
        val s = read("src/main/kotlin/com/coloros16/liquidglass/wallpaper/Lg3DWallpaperService.kt")
        val b = body(s, "applySceneConfig")
        assertTrue("种类入口", b.contains("val kind = WallpaperSettings.sceneKind(config.sceneId)"))
        assertTrue("主体场景共用月球落地点驱动", b.contains("if (body) MoonSceneDriver(session = moonLandingSession)"))
        assertTrue("雪山走推近驱动", b.contains("else SceneCameraDriver()"))
        assertTrue("渲染器拿种类", b.contains("target.setSceneKind(kind)"))
        assertTrue("月相只服务月球", b.contains("if (kind == Scene3DKind.MOON) {"))
        assertTrue("场景日志带种类", b.contains("kind=\${kind.name}"))
    }

    @Test
    fun `设置页四款入口与文案齐全`() {
        val ui = read("src/main/kotlin/com/coloros16/liquidglass/ui/SettingsActivity.kt")
        for (id in listOf("SCENE_EARTH", "SCENE_MARS", "SCENE_SATURN", "SCENE_GEOMETRY")) {
            assertTrue("缺场景入口 $id", ui.contains("WallpaperSettings.$id"))
        }
        val strings = read("src/main/res/values/strings.xml")
        for (name in listOf("earth", "mars", "saturn", "geometry")) {
            assertTrue("缺文案 $name", strings.contains("name=\"wp_3d_scene_$name\""))
        }
    }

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
}
