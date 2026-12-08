package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 局部编辑器元素注册表与偏移口径契约。
 *
 * 钉住三件事：元素清单按「编辑面+样式」给（UI 不硬编码）、键空间按态分、
 * 偏移叠加后经同一夹取保证不出屏。
 */
class ElementLayoutContractTest {

    @Test
    fun sailStyleExposesClockAndLens() {
        val ids = ElementLayout.elements(EditSurface.AOD, "aod.sail").map { it.id }
        assertEquals(listOf(ElementLayout.CLOCK, ElementLayout.LENS), ids)
    }

    @Test
    fun photoStylesExposeClockAndPhoto() {
        for (style in listOf("aod.leave_light", "aod.starmoon", "aod.door", "aod.mountain", "aod.galaxy")) {
            val ids = ElementLayout.elements(EditSurface.AOD, style).map { it.id }
            assertEquals("$style", listOf(ElementLayout.CLOCK, ElementLayout.PHOTO), ids)
        }
    }

    @Test
    fun handpaintPortraitTextExposeTheirBody() {
        assertEquals(
            listOf(ElementLayout.CLOCK, ElementLayout.PAINT),
            ElementLayout.elements(EditSurface.AOD, "aod.handpaint").map { it.id },
        )
        assertEquals(
            listOf(ElementLayout.CLOCK, ElementLayout.SUBJECT),
            ElementLayout.elements(EditSurface.AOD, "aod.portrait").map { it.id },
        )
        assertEquals(
            listOf(ElementLayout.CLOCK, ElementLayout.TEXT),
            ElementLayout.elements(EditSurface.AOD, "aod.text").map { it.id },
        )
    }

    /** 全景与跟随壁纸没有独立元素；未知样式只给时钟（不凭空造元素）。 */
    @Test
    fun fullscreenWallpaperAndUnknownOnlyExposeClock() {
        for (style in listOf("aod.fullscreen", "aod.wallpaper", "aod.unknown", "")) {
            assertEquals(
                "$style",
                listOf(ElementLayout.CLOCK),
                ElementLayout.elements(EditSurface.AOD, style).map { it.id },
            )
        }
    }

    @Test
    fun lockSurfaceOnlyExposesClock() {
        assertEquals(
            listOf(ElementLayout.CLOCK),
            ElementLayout.elements(EditSurface.LOCK, "aod.sail").map { it.id },
        )
    }

    /** 键空间按态分：aod 与 lock 同名样式不互相串。 */
    @Test
    fun keySpaceSeparatesSurfacesAndAxes() {
        assertEquals(
            "aod.aod.sail.elem.clock.dx",
            ElementLayout.key(EditSurface.AOD, "aod.sail", ElementLayout.CLOCK, 'x'),
        )
        assertEquals(
            "lock.aod.sail.elem.clock.dy",
            ElementLayout.key(EditSurface.LOCK, "aod.sail", ElementLayout.CLOCK, 'y'),
        )
        assertFalse(
            "两态键不得相同",
            ElementLayout.key(EditSurface.AOD, "aod.sail", ElementLayout.CLOCK, 'x') ==
                ElementLayout.key(EditSurface.LOCK, "aod.sail", ElementLayout.CLOCK, 'x'),
        )
    }

    @Test
    fun specLookupMatchesRegistry() {
        assertNotNull(ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.LENS))
        assertNull(ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.PHOTO))
        assertNull(ElementLayout.spec(EditSurface.AOD, "aod.sail", "nope"))
    }

    /** 缺省偏移原样通过（不得被夹取改动）。 */
    @Test
    fun zeroOffsetSurvivesClamp() {
        val spec = ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.LENS)!!
        assertEquals(ElementOffset.ZERO, ElementLayout.clampOffset(spec, ElementOffset.ZERO))
    }

    /** 夹取区间按元素半宽 + 屏边距收口：宽元素可横移范围更窄、高元素可纵移范围更窄。 */
    @Test
    fun clampRangeAccountsForElementHalfSize() {
        val clock = ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.CLOCK)!!
        val lens = ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.LENS)!!
        assertEquals(lens.defaultW * 0.5f + ElementLayout.EDGE_MARGIN, lens.minCx, 1e-6f)
        assertEquals(1f - lens.minCx, lens.maxCx, 1e-6f)
        assertTrue("时钟更宽，横向可动更窄", clock.minCx > lens.minCx)
        assertTrue("镜片更高，纵向可动更窄", lens.minCy > clock.minCy)
    }

    /** 超界偏移被夹到「元素刚好贴边」的位置，中心不越界。 */
    @Test
    fun extremeOffsetClampsInsideScreen() {
        val spec = ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.LENS)!!
        val far = ElementLayout.clampOffset(spec, ElementOffset(5f, -5f))
        val cx = spec.defaultCx + far.dx
        val cy = spec.defaultCy + far.dy
        assertTrue("cx=$cx", cx >= spec.minCx - 1e-6f && cx <= spec.maxCx + 1e-6f)
        assertTrue("cy=$cy", cy >= spec.minCy - 1e-6f && cy <= spec.maxCy + 1e-6f)
    }

    /** 偏移语义是叠加：同一偏移在不同基值元素上得到相同位移量（区间内）。 */
    @Test
    fun offsetIsAdditiveOnBasePosition() {
        val clock = ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.CLOCK)!!
        val lens = ElementLayout.spec(EditSurface.AOD, "aod.sail", ElementLayout.LENS)!!
        val off = ElementOffset(0.05f, -0.04f)
        val fromClock = ElementLayout.clampOffset(clock, off)
        val fromLens = ElementLayout.clampOffset(lens, off)
        assertEquals(off.dx, fromClock.dx, 1e-5f)
        assertEquals(off.dy, fromClock.dy, 1e-5f)
        assertEquals(off.dx, fromLens.dx, 1e-5f)
        assertEquals(off.dy, fromLens.dy, 1e-5f)
    }

    /** 元素尺寸必须为正、默认中心落在自身可动区间内。 */
    @Test
    fun everyRegisteredElementIsSelfConsistent() {
        val styles = listOf(
            "aod.sail", "aod.leave_light", "aod.starmoon", "aod.door", "aod.mountain", "aod.galaxy",
            "aod.handpaint", "aod.portrait", "aod.text", "aod.fullscreen", "aod.wallpaper", "aod.unknown",
        )
        for (style in styles) {
            for (spec in ElementLayout.elements(EditSurface.AOD, style)) {
                assertTrue("$style/${spec.id} 宽", spec.defaultW > 0f)
                assertTrue("$style/${spec.id} 高", spec.defaultH > 0f)
                assertTrue("$style/${spec.id} cx", spec.defaultCx in spec.minCx..spec.maxCx)
                assertTrue("$style/${spec.id} cy", spec.defaultCy in spec.minCy..spec.maxCy)
            }
        }
        for (spec in ElementLayout.elements(EditSurface.LOCK, "aod.sail")) {
            assertTrue("lock/${spec.id} cx", spec.defaultCx in spec.minCx..spec.maxCx)
            assertTrue("lock/${spec.id} cy", spec.defaultCy in spec.minCy..spec.maxCy)
        }
    }

    @Test
    fun engineIsPureJvm() {
        val src = File("src/main/kotlin/com/coloros16/liquidglass/engine/edit/ElementLayout.kt").readText()
        assertFalse("零 android 依赖", src.contains("android."))
    }
}
