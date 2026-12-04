package com.coloros16.liquidglass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 三态场景服务侧接线契约：走公开命令通道、事件驱动无轮询、收敛停帧、曲线模式零回归。
 */
class SceneServiceWiringContractTest {

    private fun service(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/wallpaper/Lg3DWallpaperService.kt",
    ).readText()

    private fun renderer(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/wallpaper/Gl3DSceneRenderer.kt",
    ).readText()

    private fun settings(): String = File(
        "src/main/kotlin/com/coloros16/liquidglass/wallpaper/WallpaperSettings.kt",
    ).readText()

    private fun manifestXml(): String = File("src/main/res/xml/wallpaper_lg3d.xml").readText()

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

    /**
     * 不声明 ambient 能力：该属性对应的权限是系统级，普通应用声明了也拿不到。
     *
     * 息屏事件走公开命令通道，与 ambient 声明无关，故不声明不影响三态。
     */
    @Test
    fun ambientModeNotDeclaredInWallpaperMeta() {
        assertFalse(
            "ambient 能力需系统级权限，普通应用不声明",
            manifestXml().contains("android:supportsAmbientMode"),
        )
    }

    /** 阳性对照：命令分发不经 ambient 门，故不声明也能收到三态命令。 */
    @Test
    fun commandChannelNeedsNoAmbientDeclaration() {
        val s = service()
        assertTrue("三态靠命令通道", s.contains("override fun onCommand("))
        assertFalse(
            "服务不得依赖 ambient 状态判定（该回调不可重写）",
            s.contains("onAmbientModeChanged"),
        )
        assertFalse("不得读 ambient 标志位", s.contains("isInAmbientMode"))
    }

    @Test
    fun serviceHandlesFrameworkSleepWakeCommands() {
        val s = service()
        assertTrue(
            "壁纸引擎收三态靠框架命令，不是 ambient 回调（后者非公开 API 不可重写）",
            s.contains("override fun onCommand("),
        )
        assertTrue(s.contains("\"android.wallpaper.goingtosleep\""))
        assertTrue(s.contains("\"android.wallpaper.wakingup\""))
        assertTrue(s.contains("\"android.wallpaper.keyguardgoingaway\""))
        val b = body(s, "onCommand")
        assertTrue(b.contains("COMMAND_GOING_TO_SLEEP ->"))
        assertTrue(b.contains("COMMAND_WAKING_UP ->"))
        assertTrue(b.contains("COMMAND_KEYGUARD_GOING_AWAY ->"))
        assertTrue("每条命令都要重判三态", b.contains("refreshSceneState()"))
        assertTrue("必须转交父类保持原行为", b.contains("super.onCommand("))
    }

    @Test
    fun keyguardAwayCancelsPendingLockSettle() {
        val b = body(service(), "onCommand")
        val branch = b.substringAfter("COMMAND_KEYGUARD_GOING_AWAY ->")
        assertTrue("解锁命令必须撤掉等锁屏的那一拍", branch.contains("removeCallbacks(lockSettle)"))
        assertTrue(branch.contains("applySceneState(SceneState.HOME"))
    }

    @Test
    fun screenEventsRegisteredAndUnregistered() {
        val reg = body(service(), "registerScreenState")
        assertTrue(reg.contains("Intent.ACTION_SCREEN_OFF"))
        assertTrue(reg.contains("Intent.ACTION_SCREEN_ON"))
        assertTrue(reg.contains("Intent.ACTION_USER_PRESENT"))
        assertTrue("注册前必须先摘上一次", reg.contains("unregisterScreenState()"))
        val unreg = body(service(), "unregisterScreenState")
        assertTrue(unreg.contains("unregisterReceiver(receiver)"))
        assertTrue("销毁时必须摘接收器", body(service(), "onDestroy").contains("unregisterScreenState()"))
    }

    @Test
    fun noPollingInService() {
        val s = service()
        assertFalse("禁 while(true) 轮询", s.contains("while (true)"))
        assertFalse("禁 Thread.sleep", s.contains("Thread.sleep"))
        assertFalse("禁 Timer", s.contains("Timer("))
        assertFalse("禁 ScheduledExecutor", s.contains("ScheduledExecutor"))
    }

    @Test
    fun lockSettleIsOneShotNotRepeating() {
        val s = service()
        val count = Regex("postDelayed\\(").findAll(s).count()
        assertTrue("只允许亮屏认锁屏这一处一次性延迟，实际 $count 处", count == 1)
        assertTrue(s.contains("SceneModeResolver.LOCK_SETTLE_MS"))
        assertTrue("等待必须可撤销", s.contains("removeCallbacks(lockSettle)"))
    }

    @Test
    fun framesParkOnceSceneSettled() {
        val s = service()
        assertTrue(
            "收敛后必须停帧，否则静止期空转",
            s.contains("!driver.needsFrame()"),
        )
        assertTrue("停帧时必须真的退出循环", s.contains("loopRunning = false"))
    }

    @Test
    fun loopStartResetsFrameDeltaAnchor() {
        val b = body(service(), "startLoopOnThread")
        assertTrue(
            "循环起点必须重置帧差锚点，否则灭屏回来首帧吃掉整段过渡",
            b.contains("lastSceneFrameMs = resumeAnchorMs"),
        )
    }

    @Test
    fun sceneModePushesPoseAndMaterialEachFrame() {
        val b = body(service(), "renderFrame")
        assertTrue(b.contains("driver.advance(delta)"))
        assertTrue(b.contains("pushScenePose(scene)"))
        val push = body(service(), "pushScenePose")
        assertTrue(push.contains("setScenePose(driver.pose())"))
        assertTrue(push.contains("setSceneMaterial(driver.dark(), driver.rot())"))
    }

    @Test
    fun sceneModeSetsExplicitFarPlane() {
        val b = body(service(), "applySceneConfig")
        assertTrue(
            "场景模式必须给远面，否则真值相机被裁掉全黑",
            b.contains("target.setSceneCamera(driver.farPlane())"),
        )
        assertTrue("曲线模式仍走 setCamera", b.contains("target.setCamera(config.camera)"))
    }

    @Test
    fun curveModeUnchangedWhenSceneNotSelected() {
        val b = body(service(), "applySceneConfig")
        val curveBranch = b.substringBefore("sceneActive = true")
        assertTrue(curveBranch.contains("sceneActive = false"))
        assertTrue(curveBranch.contains("WallpaperSettings.validScene(config.sceneId)"))
        assertFalse("曲线分支不得设远面", curveBranch.contains("setSceneCamera"))
    }

    @Test
    fun sceneIdDefaultsToNoneSoExistingBehaviorUnchanged() {
        val s = settings()
        assertTrue(s.contains("const val SCENE_NONE = \"\""))
        assertTrue(s.contains("sceneId: String = SCENE_NONE"))
        assertTrue("默认配置必须仍是曲线", body(s, "defaults3D").contains("sceneId = SCENE_NONE"))
    }

    @Test
    fun invalidSceneIdFallsBackToNone() {
        val b = body(settings(), "read3D")
        assertTrue(b.contains("validScene(sceneRaw)"))
        assertTrue(b.contains("else SCENE_NONE"))
    }

    /** 场景 id 决定驱动与渲染种类：月球换固定机位驱动，雪山沿用推近驱动。 */
    @Test
    fun sceneIdSelectsMatchingDriver() {
        val b = body(service(), "applySceneConfig")
        assertTrue("月球场景必须换月球驱动并共享落地点", b.contains("MoonSceneDriver(session = moonLandingSession)"))
        assertTrue("雪山场景必须用雪山驱动", b.contains("SceneCameraDriver()"))
        assertTrue("驱动选择按场景种类", b.contains("WallpaperSettings.sceneKind(config.sceneId)"))
        assertTrue("渲染器必须知道场景种类", b.contains("target.setSceneKind(kind)"))
    }

    @Test
    fun rendererMoonBranchDrawsSphereNotRidges() {
        val d = body(renderer(), "draw")
        assertTrue("月球分支必须由场景种类门控", d.contains("sceneKind == Scene3DKind.MOON"))
        assertTrue("月球分支画球体", d.contains("drawMoonSphere("))
        assertTrue("月球位置取驱动位姿", d.contains("moonScenePos"))
        assertTrue("月球半径取真值", d.contains("MoonSceneCamera.MOON_RADIUS"))
        assertTrue("雪山分支仍画山脊", d.contains("drawWorldRidges()"))
    }

    @Test
    fun rendererDrawsWorldGeometryOnlyInSceneMode() {
        val b = body(renderer(), "draw")
        assertTrue(b.contains("if (sceneMode)"))
        assertTrue(b.contains("drawWorldStars("))
        assertTrue(b.contains("drawWorldMoon("))
        assertTrue(b.contains("drawWorldRidges()"))
        val drawBlock = b.substringAfter("drawSky()")
        assertTrue("曲线模式仍画原小世界", drawBlock.contains("drawStars(elapsedSec)"))
        val curveBranch = drawBlock.substringAfter("drawStars(elapsedSec)")
        assertTrue(curveBranch.contains("drawRidge(ridgeFarBuffer"))
        assertFalse("曲线分支不得画世界几何", curveBranch.contains("drawWorldRidges"))
    }

    @Test
    fun worldGeometryBuiltFromEngineNotHardcodedInRenderer() {
        val b = body(renderer(), "buildWorldGeometry")
        assertTrue(b.contains("SceneWorldLayout.ridgeRing("))
        assertTrue(b.contains("SceneWorldLayout.starField("))
        assertTrue(b.contains("SceneWorldLayout.domeVertices("))
        assertTrue(b.contains("SceneWorldLayout.domeIndices("))
    }

    @Test
    fun ridgeShaderTakesModelAndFogAsUniforms() {
        val r = renderer()
        assertTrue("山脊顶点着色器必须吃模型矩阵才能自转", r.contains("uniform mat4 uModel;"))
        assertTrue("雾必须可按世界尺度调，否则大世界全糊", r.contains("uniform float uFogScale;"))
        assertTrue(r.contains("uniform vec3 uFogColor;"))
        assertTrue(r.contains("glGetUniformLocation(ridgeProgram, \"uFogScale\")"))
    }

    @Test
    fun curveFogScaleKeepsOriginalValue() {
        val r = renderer()
        assertTrue(
            "曲线模式雾系数必须保持原值，避免观感回归",
            r.contains("private const val CURVE_FOG_SCALE = 0.075f"),
        )
        assertTrue(r.contains("fogScale: Float = CURVE_FOG_SCALE"))
    }

    @Test
    fun sceneMaterialClampsDarkAndRot() {
        val b = body(renderer(), "setSceneMaterial")
        assertTrue(b.contains("dark.coerceIn(0f, 1f)"))
        assertTrue(b.contains("rot.coerceIn(0f, 1f)"))
    }

    /** 月球场景的光照必须按农历日推，不许沿用曲线模式的固定方向。 */
    @Test
    fun moonSceneLightComesFromLunarDay() {
        val b = body(service(), "applySceneConfig")
        assertTrue("必须取农历日", b.contains("LunarDate.dayOf(LocalDate.now())"))
        assertTrue("必须用月相真值算光照方向", b.contains("MoonScenePhrase.phaseLightDirection(day, moonLight)"))
        assertTrue("必须把光照注入月球驱动", b.contains("(driver as? MoonSceneDriver)?.setAodLight("))
        assertTrue("必须留月相诊断日志", b.contains("3d moon lunar-day="))
        val moonBlock = b.substringAfter("if (moon) {").substringBefore("driver.reset(")
        assertTrue("光照写入必须在月球分支内", moonBlock.contains("setAodLight("))
    }

    /** 月球位姿必须逐帧由驱动推给渲染器，落地点切换要留诊断日志。 */
    @Test
    fun moonPoseIsPushedEveryFrame() {
        val b = body(service(), "pushScenePose")
        assertTrue(b.contains("val moon = driver as? MoonSceneDriver"))
        assertTrue(b.contains("moon.moonPose()"))
        assertTrue(b.contains("target.setSceneMoonPose("))
        val state = body(service(), "applySceneState")
        assertTrue("落地点诊断日志必须带下标与位姿", state.contains("3d moon landing state="))
        assertTrue(state.contains("moon.landingIndex()"))
    }

    @Test
    fun moonDrawUsesCallerSuppliedLight() {
        val r = renderer()
        assertTrue("渲染器必须暴露月球位姿入口", r.contains("fun setSceneMoonPose("))
        val sphere = body(r, "drawMoonSphere")
        assertTrue("球体光照必须由调用方给", sphere.contains("light: FloatArray"))
        assertTrue("球体旋转必须由调用方给", sphere.contains("rot: FloatArray"))
        assertTrue("不得再用硬编码方向", !sphere.contains("-0.55f, 0.42f, 0.72f"))
        assertTrue(sphere.contains("glUniform3f(moonLight, light[0], light[1], light[2])"))
        assertTrue("月球场景必须用真值半径", body(r, "draw").contains("MoonSceneCamera.MOON_RADIUS"))
        assertTrue("曲线模式光照保持原值", r.contains("private val CURVE_MOON_LIGHT"))
        val world = body(r, "drawWorldMoon")
        assertTrue("曲线月球走原光照", world.contains("CURVE_MOON_LIGHT"))
        val draw = body(r, "draw")
        assertTrue("月球场景走驱动位姿", draw.contains("moonSceneRot"))
        assertTrue("月球场景走驱动光照", draw.contains("sceneMoonLight"))
    }

    /** 卫星位姿必须逐帧由驱动推给渲染器，并在月球之后绘制。 */
    @Test
    fun moonSatelliteIsPushedEveryFrame() {
        val b = body(service(), "pushScenePose")
        assertTrue(b.contains("moon.satellitePose()"))
        assertTrue(b.contains("target.setSceneSatellitePose("))
        assertTrue("卫星世界位置必须叠加月球位置", b.contains("moonPose.pos[0] + satellite.pos[0]"))
        val state = body(service(), "applySceneState")
        assertTrue("卫星转场诊断日志必须在", state.contains("3d moon satellite state="))
        assertTrue(state.contains("moon.satelliteRunning()"))

        val r = renderer()
        assertTrue("渲染器必须暴露卫星位姿入口", r.contains("fun setSceneSatellitePose("))
        assertTrue("卫星几何必须程序化构建", r.contains("private fun buildSatellite()"))
        assertTrue("卫星着色器必须独立", r.contains("SAT_VS") && r.contains("SAT_FS"))
        val draw = body(r, "draw")
        assertTrue("卫星在月球之后绘制", draw.indexOf("drawMoonSphere(") < draw.indexOf("drawSatellite()"))
        assertTrue("卫星绘制受可见性门控", draw.contains("if (satSceneVisible) drawSatellite()"))
    }

    /** 桌面落地点：厂商协议两条通道（壁纸命令 + 桌面广播）都要消费，且换点即时生效。 */
    @Test
    fun homeLandingConsumesVendorProtocol() {
        val s = service()
        assertTrue("壁纸命令通道", s.contains("const val COMMAND_LAND = \"action_land\""))
        assertTrue("位置参数键", s.contains("const val EXTRA_POSITION = \"position\""))
        assertTrue("桌面广播通道", s.contains("const val ACTION_LAND_CHANGE = \"miui.miwallpaper.action.LAND_CHANGE\""))
        val cmd = body(s, "onCommand")
        assertTrue(cmd.contains("COMMAND_LAND ->"))
        assertTrue("命令必须带位置参数进驱动", cmd.contains("extras?.getInt(EXTRA_POSITION"))
        assertTrue(cmd.contains("applyHomeLanding(position, \"cmd\")"))

        val reg = body(s, "registerLandChange")
        assertTrue(reg.contains("ACTION_LAND_CHANGE"))
        assertTrue("桌面广播跨应用，需允许外部投递", reg.contains("Context.RECEIVER_EXPORTED"))
        assertTrue("注册前先摘上一次", reg.contains("unregisterLandChange()"))
        assertTrue("销毁时必须摘接收器", body(s, "onDestroy").contains("unregisterLandChange()"))

        val apply = body(s, "applyHomeLanding")
        assertTrue(apply.contains("moon.setHomeLanding(position)"))
        assertTrue("换点后要重绘一帧", apply.contains("armSceneFrames()"))
        assertTrue("必须留诊断日志", apply.contains("3d moon land source="))
    }

    /** ColorOS 桌面不发厂商命令时，按页偏移落定推落地点：整页才换、滑动中不动。 */
    @Test
    fun homeLandingFallsBackToSettledPageOffset() {
        val s = service()
        val offsets = body(s, "onOffsetsChanged")
        assertTrue(offsets.contains("applyLandingFromOffset()"))
        assertTrue("必须记住页偏移步长", offsets.contains("offsetStep = xOffsetStep"))
        val derive = body(s, "applyLandingFromOffset")
        assertTrue(derive.contains("offsetX / step"))
        assertTrue("未落定不得换点", derive.contains("abs(raw - page) > LAND_SETTLE_EPS"))
        assertTrue(derive.contains("applyHomeLanding(page, \"offset\")"))
        assertTrue("步长缺失时不动", derive.contains("if (step <= 0f) return"))
    }

    @Test
    fun homeLandingAppliedWhenDriverIsCreated() {
        val b = body(service(), "applySceneConfig")
        val moonBlock = b.substringAfter("if (moon) {").substringBefore("driver.reset(")
        assertTrue("驱动创建时必须补上暂存落地点", moonBlock.contains("setHomeLanding(homeLanding)"))
    }

    /** 首帧偏移事件早于场景就位时，必须暂存并在场景就位后补放（否则首帧用第 0 页位姿）。 */
    @Test
    fun offsetsBeforeSceneActiveAreReplayedOnActivation() {
        val s = service()
        val offsets = body(s, "onOffsetsChanged")
        assertTrue("场景未就位时暂存待补", offsets.contains("pendingOffsetApply = true"))
        val cfg = body(s, "applySceneConfig")
        assertTrue("场景就位后必须消费暂存", cfg.contains("if (pendingOffsetApply)"))
        assertTrue("补放镜头位移", cfg.contains("beginShiftAnimation()"))
        assertTrue("补放落地点", cfg.contains("applyLandingFromOffset()"))
    }
}
