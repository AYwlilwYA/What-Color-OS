package com.coloros16.liquidglass.engine

import kotlin.math.abs
import kotlin.random.Random

/**
 * 月球场景的三态相机驱动：机位固定，三态差异由视场角、暗态与月球落点承担。
 *
 * 位置与注视点在过渡中不变，过渡期按弹簧曲线同步推进相机通道与月球位姿；
 * 帧由调用方帧回调驱动，收敛后调用方据 [needsFrame] 停帧。
 */
class MoonSceneDriver(
    initial: SceneState = SceneState.AOD,
    private val random: Random = Random.Default,
    private val session: MoonLandingSession = MoonLandingSession(),
) : SceneDriver {

    override val current = SceneCameraLerp.Pose()
    override val target = SceneCameraLerp.Pose()
    private val start = SceneCameraLerp.Pose()
    private val renderPose = CameraPose()

    private val aodLight = floatArrayOf(0f, 0f, -1f)
    private val moonCurrent = MoonSceneLanding.Pose()
    private val moonTarget = MoonSceneLanding.Pose()
    private val moonStart = MoonSceneLanding.Pose()
    private val moonLandingStart = MoonSceneLanding.Pose()
    private var elapsedMs = MoonSceneLanding.LAND_MS
    private var moonLandingElapsedMs = 0L
    private var moonLandingActive = false
    private var homeIndex = MoonSceneLanding.HOME_DEFAULT_INDEX

    private var flyActive = false
    private var flyElapsedMs = 0L
    private var flyFromZ = 0f
    private var flyFromFov = 0f

    private val satelliteCurrent = MoonSceneSatellite.Pose()
    private val satelliteStart = MoonSceneSatellite.Pose()
    private val satelliteOut = MoonSceneSatellite.Pose()
    private val satelliteOffset = FloatArray(3)
    private var satelliteTransit: MoonSceneSatellite.Transition? = null
    private var satelliteElapsedMs = 0L

    override var state: SceneState = initial
        private set

    /** 当前落地点下标：息屏为 -1。 */
    fun landingIndex(): Int = landingIndexFor(state)

    /** 下一次进锁屏要用的落地点下标；进息屏时预先抽好，供蒙层与壁纸同帧对齐。 */
    fun pendingLockLandingIndex(): Int = session.pendingIndex()

    /** 当前桌面落地点下标。 */
    fun homeLandingIndex(): Int = homeIndex

    /** 当前月球位姿，逐帧推给渲染器。 */
    fun moonPose(): MoonSceneLanding.Pose = moonCurrent

    /** 目标月球位姿：落地点切换完成后的终值。 */
    fun moonTargetPose(): MoonSceneLanding.Pose = moonTarget

    /** 当前卫星位姿：位置为相对月球球心的偏移（已含落点随机偏移）。 */
    fun satellitePose(): MoonSceneSatellite.Pose {
        satelliteOut.copyFrom(satelliteCurrent)
        satelliteOut.pos[0] += satelliteOffset[0]
        satelliteOut.pos[1] += satelliteOffset[1]
        satelliteOut.pos[2] += satelliteOffset[2]
        return satelliteOut
    }

    /** 是否有卫星转场在推进（诊断用）。 */
    fun satelliteRunning(): Boolean = satelliteTransit != null

    /** 是否有解锁飞离段在推进（诊断用）。 */
    fun flyRunning(): Boolean = flyActive

    /** 息屏光照方向：由月相决定，配置变更时注入。 */
    fun setAodLight(x: Float, y: Float, z: Float) {
        aodLight[0] = x
        aodLight[1] = y
        aodLight[2] = z
        if (state == SceneState.AOD && elapsedMs >= MoonSceneLanding.LAND_MS) {
            MoonSceneLanding.target(SceneState.AOD, -1, aodLight, moonTarget)
            moonCurrent.copyFrom(moonTarget)
        }
    }

    /**
     * 设置桌面落地点下标：当前已在桌面时按落点切换时长平滑换位姿，其它态暂存待进入桌面生效。
     *
     * 返回落地点是否真的变化；变化但当前不在桌面时返回 false（画面无需重绘）。
     */
    fun setHomeLanding(index: Int): Boolean {
        val next = index.coerceIn(0, MoonSceneCamera.HOME_PHRASES.size - 1)
        if (next == homeIndex) return false
        homeIndex = next
        if (state != SceneState.HOME) return false
        MoonSceneLanding.target(SceneState.HOME, homeIndex, aodLight, moonTarget)
        if (elapsedMs < MoonSceneLanding.LAND_MS) {
            moonLandingActive = false
            return true
        }
        moonLandingStart.copyFrom(moonCurrent)
        moonLandingElapsedMs = 0L
        moonLandingActive = true
        return true
    }

    /** 目标态是否与当前已宣告态不同（用于只换一次目标）。 */
    override fun retarget(next: SceneState, snap: Boolean): Boolean {
        val prev = state
        val changed = next != state
        state = next
        if (!changed) {
            if (snap) snapToTargets()
            return false
        }
        moonLandingActive = false
        moonLandingElapsedMs = 0L
        MoonSceneCamera.target(next, target)
        flyActive = false
        if (next == SceneState.HOME && prev == SceneState.LOCK && !snap) {
            flyActive = true
            flyElapsedMs = 0L
            flyFromZ = current.pz
            flyFromFov = MoonSceneCamera.fovAt(current.state)
        }
        if (next == SceneState.LOCK) {
            session.consume(prev == SceneState.LOCK, random)
        } else if (next == SceneState.AOD) {
            session.prePick(prev == SceneState.LOCK, random)
        } else {
            session.leaveLock()
        }
        MoonSceneLanding.target(next, landingIndexFor(next), aodLight, moonTarget)
        planSatellite(next)
        if (snap) {
            snapToTargets()
        } else {
            start.copyFrom(current)
            moonStart.copyFrom(moonCurrent)
            elapsedMs = 0L
        }
        return true
    }

    /** 首次建立：直接把当前位姿摆到该态，不走过渡。 */
    override fun reset(to: SceneState) {
        state = to
        moonLandingActive = false
        moonLandingElapsedMs = 0L
        MoonSceneCamera.target(to, target)
        if (to == SceneState.LOCK) {
            session.consume(false, random)
        } else if (to == SceneState.AOD) {
            session.prePick(false, random)
        } else {
            session.leaveLock()
        }
        MoonSceneLanding.target(to, landingIndexFor(to), aodLight, moonTarget)
        planSatellite(to)
        snapToTargets()
    }

    /** 推进一帧；[deltaMs] 为距上一帧的毫秒差。 */
    override fun advance(deltaMs: Long) {
        val step = deltaMs.coerceAtLeast(0L)
        if (elapsedMs < MoonSceneLanding.LAND_MS) {
            elapsedMs = (elapsedMs + step).coerceAtMost(MoonSceneLanding.LAND_MS)
            if (elapsedMs >= MoonSceneLanding.LAND_MS) {
                snapToTargets()
            } else {
                val f = MoonSceneLanding.springFraction(elapsedMs.toFloat() / MoonSceneLanding.LAND_MS)
                blendPose(start, target, f, current)
                current.elapsed = elapsedMs / 1000f
                MoonSceneLanding.lerpPose(moonStart, moonTarget, f, moonCurrent)
            }
        }
        advanceMoonLanding(step)
        advanceSatellite(step)
        if (flyActive) {
            flyElapsedMs += step
            if (flyElapsedMs >= MoonSceneCamera.FLY_AWAY_MS + MoonSceneCamera.FLY_COME_MS) {
                flyActive = false
            }
        }
    }

    override fun needsFrame(): Boolean =
        elapsedMs < MoonSceneLanding.LAND_MS || satelliteTransit != null || flyActive || moonLandingActive

    /** 取渲染器位姿：位置直取、朝向由注视点反解、视场角按状态量插值；解锁段走飞离两段。 */
    override fun pose(): CameraPose {
        renderPose.x = current.px
        renderPose.y = current.py
        renderPose.z = if (flyActive) flyZ() else current.pz
        SnowMountainCamera.anglesFromForward(
            current.lx - current.px,
            current.ly - current.py,
            current.lz - current.pz,
            renderPose,
        )
        renderPose.rollDeg = 0f
        renderPose.fovDeg = if (flyActive) flyFov() else MoonSceneCamera.fovAt(current.state)
        return renderPose
    }

    /** 飞离段的相机纵向位置：先 500ms 拉到远端，再 1000ms 回到起始机位。 */
    private fun flyZ(): Float {
        val away = decelerate(flyElapsedMs.toFloat() / MoonSceneCamera.FLY_AWAY_MS.toFloat())
        if (flyElapsedMs <= MoonSceneCamera.FLY_AWAY_MS) {
            return flyFromZ + (MoonSceneCamera.CAMERA_Z_FLY - flyFromZ) * away
        }
        val come = decelerate(
            (flyElapsedMs - MoonSceneCamera.FLY_AWAY_MS).toFloat() / MoonSceneCamera.FLY_COME_MS.toFloat(),
        )
        return MoonSceneCamera.CAMERA_Z_FLY +
            (MoonSceneCamera.CAMERA_Z - MoonSceneCamera.CAMERA_Z_FLY) * come
    }

    /** 飞离段的视场角：先到 14°，再收到桌面的 10°。 */
    private fun flyFov(): Float {
        val away = decelerate(flyElapsedMs.toFloat() / MoonSceneCamera.FLY_AWAY_MS.toFloat())
        if (flyElapsedMs <= MoonSceneCamera.FLY_AWAY_MS) {
            return flyFromFov + (MoonSceneCamera.FOV_FLY_AWAY - flyFromFov) * away
        }
        val come = decelerate(
            (flyElapsedMs - MoonSceneCamera.FLY_AWAY_MS).toFloat() / MoonSceneCamera.FLY_COME_MS.toFloat(),
        )
        return MoonSceneCamera.FOV_FLY_AWAY +
            (MoonSceneCamera.FOV_HOME - MoonSceneCamera.FOV_FLY_AWAY) * come
    }

    /** 减速曲线：与系统 DecelerateInterpolator 同形。 */
    private fun decelerate(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return 1f - (1f - x) * (1f - x)
    }

    /** 远面须盖住整层星壳：星壳半径加机位距离再留余量。 */
    override fun farPlane(): Float = SceneWorldLayout.STAR_RADIUS + abs(MoonSceneCamera.CAMERA_Z) + 30f

    /** 当前压暗量（世界层材质用，息屏为 1）。 */
    override fun dark(): Float = current.dark

    /** 月球场景无山体自转通道，恒 0。 */
    override fun rot(): Float = current.rot

    private fun landingIndexFor(targetState: SceneState): Int = when (targetState) {
        SceneState.AOD -> -1
        SceneState.LOCK -> session.currentIndex()
        SceneState.HOME -> homeIndex
    }

    private fun snapToTargets() {
        current.copyFrom(target)
        current.elapsed = 0f
        moonCurrent.copyFrom(moonTarget)
        elapsedMs = MoonSceneLanding.LAND_MS
        moonLandingActive = false
        moonLandingElapsedMs = 0L
        flyActive = false
        flyElapsedMs = 0L
        snapSatellite()
    }

    /** 桌面换点：月球位姿按落点切换时长减速插值，光照方向随位姿一起走，避免整面明暗跳变。 */
    private fun advanceMoonLanding(step: Long) {
        if (!moonLandingActive) return
        moonLandingElapsedMs += step
        if (moonLandingElapsedMs >= MoonSceneCamera.LAND_SWITCH_MS) {
            moonLandingActive = false
            moonCurrent.copyFrom(moonTarget)
            return
        }
        val f = decelerate(moonLandingElapsedMs.toFloat() / MoonSceneCamera.LAND_SWITCH_MS.toFloat())
        MoonSceneLanding.lerpPose(moonLandingStart, moonTarget, f, moonCurrent)
    }

    /** 按目标态布置卫星转场：起点取当前位姿，锁屏按落点档与概率决定是否飞入。 */
    private fun planSatellite(next: SceneState) {
        satelliteStart.copyFrom(satelliteCurrent)
        satelliteElapsedMs = 0L
        when (next) {
            SceneState.AOD -> satelliteTransit = MoonSceneSatellite.aodTransition()
            SceneState.LOCK -> {
                if (MoonSceneSatellite.fliesOnLock(landingIndexFor(next), random)) {
                    for (k in 0..2) {
                        satelliteOffset[k] =
                            (random.nextFloat() - 0.5f) * 2f * MoonSceneSatellite.OFFSET_JITTER
                    }
                    satelliteTransit = MoonSceneSatellite.lockTransition()
                } else {
                    satelliteTransit = null
                    satelliteCurrent.visible = false
                }
            }
            SceneState.HOME -> satelliteTransit = MoonSceneSatellite.homeTransition()
        }
    }

    /** 推进卫星转场；到终点后释放转场。 */
    private fun advanceSatellite(deltaMs: Long) {
        val transit = satelliteTransit ?: return
        satelliteElapsedMs = (satelliteElapsedMs + deltaMs).coerceAtMost(transit.durationMs)
        transit.sample(satelliteStart, satelliteElapsedMs, satelliteCurrent)
        if (satelliteElapsedMs >= transit.durationMs) satelliteTransit = null
    }

    /** 卫星直接摆到转场终点。 */
    private fun snapSatellite() {
        val transit = satelliteTransit ?: return
        transit.sample(satelliteStart, transit.durationMs, satelliteCurrent)
        satelliteElapsedMs = transit.durationMs
        satelliteTransit = null
    }

    private fun blendPose(from: SceneCameraLerp.Pose, to: SceneCameraLerp.Pose, f: Float, out: SceneCameraLerp.Pose) {
        out.px = from.px + (to.px - from.px) * f
        out.py = from.py + (to.py - from.py) * f
        out.pz = from.pz + (to.pz - from.pz) * f
        out.lx = from.lx + (to.lx - from.lx) * f
        out.ly = from.ly + (to.ly - from.ly) * f
        out.lz = from.lz + (to.lz - from.lz) * f
        out.dark = from.dark + (to.dark - from.dark) * f
        out.rot = from.rot + (to.rot - from.rot) * f
        out.state = from.state + (to.state - from.state) * f
        out.height = from.height + (to.height - from.height) * f
    }
}
