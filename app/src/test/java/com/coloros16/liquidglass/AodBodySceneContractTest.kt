package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.AodBodyScene
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.ui.aod.AodBodyAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跟随壁纸样式的息屏球体按 3D 场景种类取图，不再一律画月球。
 *
 * 原行为：任何场景（地球/火星/土星/几何/雪山）都画月球贴图，与桌面壁纸对不上。
 */
class AodBodySceneContractTest {

    @Test
    fun planetsDrawTheirOwnBody() {
        assertEquals(Scene3DKind.EARTH, AodBodyScene.bodyOf(Scene3DKind.EARTH))
        assertEquals(Scene3DKind.MARS, AodBodyScene.bodyOf(Scene3DKind.MARS))
        assertEquals(Scene3DKind.SATURN, AodBodyScene.bodyOf(Scene3DKind.SATURN))
        assertEquals(Scene3DKind.MOON, AodBodyScene.bodyOf(Scene3DKind.MOON))
    }

    /** 曲线模式没有 3D 场景配置，沿用月球近似，避免改既有观感。 */
    @Test
    fun curveKeepsMoonApproximation() {
        assertEquals(Scene3DKind.MOON, AodBodyScene.bodyOf(Scene3DKind.CURVE))
    }

    /** 几何与雪山不是球体：留黑底，不再拿月球顶替。 */
    @Test
    fun nonSphereScenesDrawNoBody() {
        assertNull(AodBodyScene.bodyOf(Scene3DKind.GEOMETRY))
        assertNull(AodBodyScene.bodyOf(Scene3DKind.SNOW_MOUNTAIN))
    }

    @Test
    fun radiusAndAmbientFollowSceneTruth() {
        assertEquals(1f, AodBodyScene.radiusOf(Scene3DKind.MOON), 1e-6f)
        assertEquals(Scene3DKind.EARTH.radius, AodBodyScene.radiusOf(Scene3DKind.EARTH), 1e-6f)
        assertEquals(0.22f, AodBodyScene.ambientOf(Scene3DKind.MOON, 0.22f), 1e-6f)
        assertEquals(Scene3DKind.MARS.ambient, AodBodyScene.ambientOf(Scene3DKind.MARS, 0.22f), 1e-6f)
    }

    /** 可画天体都必须有反照率资产，月球另有法线；几何/雪山没有资产。 */
    @Test
    fun everyDrawableBodyHasAlbedoAsset() {
        for (kind in Scene3DKind.values()) {
            val body = AodBodyScene.bodyOf(kind) ?: continue
            assertNotNull("$kind 缺反照率资产", AodBodyAssets.albedoOf(body))
            assertTrue("资产路径应为 webp", AodBodyAssets.albedoOf(body)!!.endsWith(".webp"))
        }
        assertNotNull(AodBodyAssets.normalOf(Scene3DKind.MOON))
        assertNull(AodBodyAssets.normalOf(Scene3DKind.EARTH))
        assertNull(AodBodyAssets.albedoOf(Scene3DKind.GEOMETRY))
    }
}
