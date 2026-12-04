package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 启航镜片光学畸变、缩放恒等、快速回正与入息屏不反拉契约测试。 */
class SailLensOpticsTest {

    private val rendererSource =
        File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodLensRenderer.kt").readText()

    @Test
    fun shaderUsesAdditiveDistortionFormulaWithoutRimInversion() {
        assertTrue(
            "片元畸变公式必须保留 2.0 基准项，避免外圈倒折",
            rendererSource.contains("vec2 warped = d * (2.0 - uDistortion * dot(d, d)) * uZoom;"),
        )
        // 静止息屏外缘（r = 0.22）畸变系数必须保持正值，不发生倒折镜像
        val r = SailLensMotion.RADIUS
        val uDistortion = SailLensMotion.DISTORTION / r
        val factorAtRim = 2f - uDistortion * (r * r)
        assertTrue("外缘畸变因子必须为正：$factorAtRim", factorAtRim > 0f)
    }

    @Test
    fun expandedZoomMatchesBackdropIdentityWithTwoFactor() {
        val uZoom1 = SailLensMotion.wallpaperSampleZoom(1.24f, 1.0f, 1.0f)
        assertEquals("1.0 倍壁纸下 2 * uZoom 必须恒等为 1.0", 1.0f, 2f * uZoom1, 1e-5f)
        val uZoomLock = SailLensMotion.wallpaperSampleZoom(1.24f, 1.1f, 1.0f)
        assertEquals("1.1 倍锁屏壁纸下 2 * uZoom 必须精确等于 1/1.1", 1f / 1.1f, 2f * uZoomLock, 1e-5f)
    }

    @Test
    fun enterAodEdgesDoNotFightCollapseCurve() {
        val raw = SailLensMotion.Pose()
        val aligned = SailLensMotion.Pose()
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            for (t in listOf(0.05f, 0.15f, 0.25f)) {
                SailLensMotion.sample(edge, t, 0.5f, 0.435f, 1.24f, raw)
                SailLensMotion.sample(edge, t, 0.5f, 0.435f, 1.24f, aligned)
                val a = SailLensMotion.wallpaperAlignment(edge, t)
                SailLensMotion.alignWallpaperPose(aligned, edge, a)
                assertEquals("edge=$edge t=$t 不得被反拉回全屏", raw.scale, aligned.scale, 1e-6f)
            }
        }
    }

    @Test
    fun exitAodSnapsPhotoUprightEarlyAndEnterStaysUpright() {
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.AOD_TO_HOME)) {
            assertEquals("展开中段照片必须已正立", 0f, SailLensMotion.wallpaperAngle(edge, 0.15f, -137f), 1e-5f)
            assertEquals("展开末段照片必须正立", 0f, SailLensMotion.wallpaperAngle(edge, 0.85f, -137f), 1e-5f)
        }
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            assertEquals("收拢全程照片保持正立", 0f, SailLensMotion.wallpaperAngle(edge, 0.3f, -137f), 1e-5f)
        }
    }

    @Test
    fun aodHomeBlurCrossfadesSmoothlyWithoutSnap() {
        assertEquals("AOD->HOME 起点保留满模糊", 22f, SailLensMotion.lensBlur(TransitionEdge.AOD_TO_HOME, 0f, 22f), 1e-4f)
        assertEquals("AOD->HOME 300ms 后圆内转清", 0f, SailLensMotion.lensBlur(TransitionEdge.AOD_TO_HOME, 0.35f, 16f), 1e-4f)
        assertEquals("HOME->AOD 起点从清晰起步", 0f, SailLensMotion.lensBlur(TransitionEdge.HOME_TO_AOD, 0f, 16f), 1e-4f)
        assertEquals("HOME->AOD 后段汇入满模糊", 22f, SailLensMotion.lensBlur(TransitionEdge.HOME_TO_AOD, 0.9f, 22f), 1e-4f)
    }

    @Test
    fun lockHomeWallpaperBlurDoesNotFlashBlurry() {
        for (t in listOf(0f, 0.14f, 0.3f, 0.5f, 1f)) {
            assertEquals(0f, SailLensMotion.wallpaperBlur(TransitionEdge.LOCK_TO_HOME, t, 1f), 1e-6f)
            assertEquals(0f, SailLensMotion.wallpaperBlur(TransitionEdge.HOME_TO_LOCK, t, 1f), 1e-6f)
        }
    }

    @Test
    fun homeToAodLensFadesInSmoothlyAndPreviewHonorsVisibleAndSourceWallpaper() {
        assertEquals(0f, SailLensMotion.wallpaperVisibility(TransitionEdge.HOME_TO_AOD, 0f, 1f), 1e-6f)
        val mid = SailLensMotion.wallpaperVisibility(TransitionEdge.HOME_TO_AOD, 0.09f, 1f)
        assertTrue("HOME->AOD 前段镜片平滑渐入：$mid", mid in 0.2f..0.8f)
        assertEquals(1f, SailLensMotion.wallpaperVisibility(TransitionEdge.HOME_TO_AOD, 0.20f, 1f), 1e-6f)

        val preview = File("src/main/kotlin/com/coloros16/liquidglass/ui/aod/AodPreviewView.kt").readText()
        assertTrue("桌面图标入场必须叠乘内容窗口可见度", preview.contains("iconPose.alpha * visible.coerceIn(0f, 1f)"))
        assertTrue("边内底图必须取起点态壁纸供交叉淡出", preview.contains("wallpaperOf(e.from)"))
    }

    @Test
    fun transitionDistortionNeverFoldsBackWhileStaticAodIsUnchanged() {
        assertEquals(
            "静止息屏畸变不得被改动",
            SailLensMotion.DISTORTION,
            SailLensMotion.transitionDistortion(null, SailLensMotion.RADIUS, SailLensMotion.DISTORTION),
            1e-6f,
        )
        val pose = SailLensMotion.Pose()
        val edges = listOf(
            TransitionEdge.AOD_TO_LOCK,
            TransitionEdge.AOD_TO_HOME,
            TransitionEdge.LOCK_TO_AOD,
            TransitionEdge.HOME_TO_AOD,
        )
        for (edge in edges) {
            for (i in 1..19) {
                val t = i / 20f
                SailLensMotion.sample(edge, t, 0.5f, 0.435f, 1.24f, pose)
                val d = SailLensMotion.transitionDistortion(edge, pose.scale, pose.distortion)
                if (pose.scale >= 0.34f) {
                    val derivAtRim = 2f - 3f * (d / pose.scale) * (pose.scale * pose.scale)
                    assertTrue("edge=$edge t=$t scale=${pose.scale} 不得回折：$derivAtRim", derivAtRim > 0f)
                }
            }
        }
    }

    @Test
    fun aodWidgetClearsBeforeLockAppearsAndWaitsUntilMarbleSettles() {
        assertEquals(1f, SailLensMotion.aodWidgetVisibility(null, 0f, 1f), 1e-6f)
        for (edge in listOf(TransitionEdge.AOD_TO_LOCK, TransitionEdge.AOD_TO_HOME)) {
            assertEquals("离开息屏前段已清空息屏小组件", 0f, SailLensMotion.aodWidgetVisibility(edge, 0.25f, 1f), 1e-5f)
        }
        for (edge in listOf(TransitionEdge.LOCK_TO_AOD, TransitionEdge.HOME_TO_AOD)) {
            assertEquals("收拢前半段不提前露出息屏小组件", 0f, SailLensMotion.aodWidgetVisibility(edge, 0.55f, 1f), 1e-5f)
            assertEquals("落位末段息屏小组件完全显现", 1f, SailLensMotion.aodWidgetVisibility(edge, 1f, 1f), 1e-5f)
        }
    }

    @Test
    fun hookKeepsAodActiveOnUnifiedShadeHostAndCapsUnlockDuration() {
        val stage = File("src/main/kotlin/com/coloros16/liquidglass/hook/aod/AodStageHook.kt").readText()
        assertTrue("共用锁屏宿主落位息屏时必须保持息屏面", stage.contains("private fun isDozingOnLockHost("))
        assertTrue("启航解锁边必须走系统解锁时长", stage.contains("edge == TransitionEdge.LOCK_TO_HOME && id == AodStyleCatalog.ID_SAIL"))
        assertTrue("共用锁屏宿主必须联动隐显通知列表", stage.contains("private fun findLockNotifications("))
    }

    @Test
    fun stalledSystemPumpHandsOffToInternalTimelineFromCurrentT() {
        var now = 1000L
        val clock = com.coloros16.liquidglass.engine.TransitionClock { now }
        val bridge = com.coloros16.liquidglass.engine.TransitionBridge(
            com.coloros16.liquidglass.engine.ScreenMetrics(1440f, 3168f, 3.5f),
            clock = clock,
        )
        bridge.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0f)
        now += 20L
        bridge.onSystemProgress(TransitionEdge.AOD_TO_LOCK, 0.016f)
        assertTrue("刚写出中间帧时未卡死", !clock.pumpStalled())
        now += 100L
        assertTrue("100ms 停在 0.016 必须判卡死", clock.pumpStalled())
        assertTrue("卡死后内部时间轴必须接管", bridge.ensurePlaying(TransitionEdge.AOD_TO_LOCK, 1000L))
        val st = clock.state()
        assertEquals("接管起点沿用当前进度不回跳", 0.016f, st.t, 1e-5f)
        assertTrue("接管后处于播放态", st.playing)
    }
}
