package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.ClockAnchor
import com.coloros16.liquidglass.engine.ClockAnchorMapper
import com.coloros16.liquidglass.engine.WidgetRectPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockAnchorMapperTest {

    private val clockSingle = "com.coloros.widget.smallweather.OppoWeatherSingle"
    private val clockVertical = "com.coloros.widget.smallweather.OppoWeatherVertical"

    @Test
    fun exactClockComponentsMatch() {
        assertEquals(ClockAnchorMapper.Match.EXACT, ClockAnchorMapper.match("com.coloros.alarmclock", clockSingle))
        assertEquals(ClockAnchorMapper.Match.EXACT, ClockAnchorMapper.match("com.coloros.alarmclock", clockVertical))
    }

    @Test
    fun samePackageFallsBackToPackageMatch() {
        assertEquals(
            ClockAnchorMapper.Match.PACKAGE,
            ClockAnchorMapper.match("com.coloros.alarmclock", "com.coloros.widget.launcher.LauncherWidgetOne"),
        )
        assertEquals(ClockAnchorMapper.Match.PACKAGE, ClockAnchorMapper.match("com.coloros.alarmclock", null))
    }

    @Test
    fun otherPackagesAreNotClock() {
        assertEquals(ClockAnchorMapper.Match.NONE, ClockAnchorMapper.match("com.coloros.weather", clockSingle))
        assertEquals(ClockAnchorMapper.Match.NONE, ClockAnchorMapper.match(null, clockSingle))
        assertEquals(ClockAnchorMapper.Match.NONE, ClockAnchorMapper.match("com.example.clock", "com.example.ClockWidget"))
    }

    @Test
    fun widgetRectMapsToNormalizedCenterAndScale() {
        val anchor = ClockAnchorMapper.fromWidgetRect(
            WidgetRectPx(left = 100, top = 200, right = 500, bottom = 400),
            screenW = 1000,
            screenH = 2000,
            lockClockHeightPx = 100f,
        )
        requireNotNull(anchor)
        assertEquals(0.3f, anchor.centerX, 0.0001f)
        assertEquals(0.15f, anchor.centerY, 0.0001f)
        assertEquals(2f, anchor.scale, 0.0001f)
        assertEquals(1f, anchor.alpha, 0.0001f)
    }

    @Test
    fun unknownLockClockHeightKeepsUnitScale() {
        val anchor = ClockAnchorMapper.fromWidgetRect(
            WidgetRectPx(0, 0, 300, 150),
            screenW = 1080,
            screenH = 2400,
            lockClockHeightPx = 0f,
        )
        requireNotNull(anchor)
        assertEquals(1f, anchor.scale, 0.0001f)
    }

    @Test
    fun scaleIsClampedToSafeRange() {
        val tiny = ClockAnchorMapper.fromWidgetRect(
            WidgetRectPx(0, 0, 100, 10),
            screenW = 1080,
            screenH = 2400,
            lockClockHeightPx = 400f,
        )
        assertEquals(ClockAnchorMapper.SCALE_MIN, requireNotNull(tiny).scale, 0.0001f)
        val huge = ClockAnchorMapper.fromWidgetRect(
            WidgetRectPx(0, 0, 100, 1000),
            screenW = 1080,
            screenH = 2400,
            lockClockHeightPx = 50f,
        )
        assertEquals(ClockAnchorMapper.SCALE_MAX, requireNotNull(huge).scale, 0.0001f)
    }

    @Test
    fun homeAnchorPriorityPrefersWidgetThenStatusBarThenHidden() {
        val widget = ClockAnchor(centerX = 0.4f, centerY = 0.3f, scale = 2f)
        val status = ClockAnchor(centerX = 0.9f, centerY = 0.03f, scale = 0.2f)

        assertEquals(widget, ClockAnchorMapper.pickHomeAnchor(widget, status))
        assertEquals(status, ClockAnchorMapper.pickHomeAnchor(null, status))

        val hidden = ClockAnchorMapper.pickHomeAnchor(null, null)
        assertEquals("两路真机终点皆无则淡出", 0f, hidden.alpha, 0.0001f)
        assertEquals(ClockAnchorMapper.HOME_FALLBACK, hidden)
    }

    /** 真机兜底与预览演示位必须是两个常量：真机淡出，预览飞顶栏。 */
    @Test
    fun deviceFallbackAndPreviewDemoAreDistinct() {
        assertEquals("真机兜底不可见", 0f, ClockAnchorMapper.HOME_FALLBACK.alpha, 1e-6f)
        assertEquals("预览演示位可见", 1f, ClockAnchorMapper.HOME_PREVIEW_DEMO.alpha, 1e-6f)
        assertNotEquals(ClockAnchorMapper.HOME_FALLBACK, ClockAnchorMapper.HOME_PREVIEW_DEMO)
    }

    @Test
    fun previewDemoSitsInStatusBarBandAndShrinks() {
        val f = ClockAnchorMapper.HOME_PREVIEW_DEMO
        assertTrue("顶栏带内", f.centerY <= 0.05f)
        assertTrue("靠左", f.centerX < 0.25f)
        assertTrue("必须明显缩小", f.scale < 0.3f)
        assertTrue("缩放在安全区间内", f.scale >= ClockAnchorMapper.SCALE_MIN)
    }

    @Test
    fun targetRectSupportsStatusBarClock() {
        val anchor = ClockAnchorMapper.fromTargetRect(
            WidgetRectPx(920, 40, 1010, 90),
            screenW = 1080,
            screenH = 2400,
            lockClockHeightPx = 300f,
        )
        requireNotNull(anchor)
        assertEquals(965f / 1080f, anchor.centerX, 0.0001f)
        assertEquals(65f / 2400f, anchor.centerY, 0.0001f)
        assertEquals(50f / 300f, anchor.scale, 0.0001f)
    }

    @Test
    fun invalidInputsReturnNull() {
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(0, 0, 100, 100), 0, 2400, 100f))
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(0, 0, 100, 100), 1080, 0, 100f))
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(10, 10, 10, 100), 1080, 2400, 100f))
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(10, 10, 100, 10), 1080, 2400, 100f))
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(1080, 0, 1200, 100), 1080, 2400, 100f))
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(0, 2400, 100, 2500), 1080, 2400, 100f))
        // 相邻页只露一部分：中心在屏外
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(-900, 0, 100, 200), 1080, 2400, 100f))
        assertNull(ClockAnchorMapper.fromWidgetRect(WidgetRectPx(1000, 0, 2000, 200), 1080, 2400, 100f))
    }

    @Test
    fun homeFallbackPointsToStatusBarBandNotScreenCenter() {
        val f = ClockAnchorMapper.HOME_FALLBACK
        assertEquals("兜底不可见", 0f, f.alpha, 1e-6f)
        assertTrue("兜底在顶栏带内", f.centerY <= 0.05f)
        assertTrue("兜底靠左", f.centerX < 0.25f)
        assertTrue("兜底必须明显缩小", f.scale < 0.3f)
    }

    @Test
    fun saneScreenSizeUsesRealDisplayAndFixesPortraitSwap() {
        assertEquals(1080 to 2376, ClockAnchorMapper.saneScreenSize(1080, 2376, portrait = true))
        assertEquals(1080 to 2376, ClockAnchorMapper.saneScreenSize(2376, 1080, portrait = true))
        assertEquals(2376 to 1080, ClockAnchorMapper.saneScreenSize(2376, 1080, portrait = false))
        assertNull(ClockAnchorMapper.saneScreenSize(0, 2376, portrait = true))
        assertNull(ClockAnchorMapper.saneScreenSize(1080, 0, portrait = true))
        assertNull(ClockAnchorMapper.saneScreenSize(-1, -1, portrait = true))
    }

    @Test
    fun statusBarAnchorPassesHeightCheckWithRealScreenSize() {
        // 状态栏时钟实测矩形：rootView 仅 160px 高时旧口径 centerY=0.5 被拒；真实屏高下应通过
        val rect = WidgetRectPx(120, 60, 260, 110)
        val anchor = ClockAnchorMapper.fromTargetRect(rect, 1440, 3168, 300f)
        requireNotNull(anchor)
        assertTrue("真实屏高下 centerY 在顶栏带内", anchor.centerY <= 0.2f)
        assertEquals(85f / 3168f, anchor.centerY, 1e-4f)
        assertNull("旧口径 160px 屏高把真实状态栏时钟误拒", ClockAnchorMapper.fromTargetRect(
            rect, 1440, 160, 300f,
        )?.takeIf { it.centerY <= 0.2f })
    }
}
