package com.coloros16.liquidglass.ui.aod

import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.ClockAnchor
import com.coloros16.liquidglass.engine.ContentAnchor
import com.coloros16.liquidglass.engine.FullAodMotion
import com.coloros16.liquidglass.engine.HandPaintLayout
import com.coloros16.liquidglass.engine.HandPaintSource
import com.coloros16.liquidglass.engine.PhotoStyle
import com.coloros16.liquidglass.engine.PhotoStyleMotion
import com.coloros16.liquidglass.engine.PortraitSource
import com.coloros16.liquidglass.engine.SceneContract
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SailLensMotion
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.HomeTransitionOverride
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.effect.EffectSettings

/** 连续场景样式：一份契约覆盖三态，u=0 息屏、0.5 锁屏、1 桌面。 */
class AodSceneSpec(
    val contract: SceneContract,
    val clockAnchors: Map<SceneState, ClockAnchor>,
    val lens: Boolean = false,
    val photo: PhotoStyle? = null,
    val sky: Boolean = false,
    val handPaintStyle: Int = 0,
    val contentAnchor: ContentAnchor? = null,
    val portrait: Boolean = false,
    val moon: Boolean = false,
    val superScene: Scene3DKind? = null,
)

/** 场景样式目录：只有声明为 SCENE 的样式在这里提供世界与时钟锚点。 */
object AodSceneCatalog {

    private val sailContract = SceneContract(id = "aod.scene.sail")

    /** 启航镜片在息屏时位于中心偏上，纵向再叠加防烧屏漂移。 */
    private val sailClockAnchors = mapOf(
        SceneState.AOD to ClockAnchor(centerX = 0.50f, centerY = 0.435f, scale = 1.0f),
        SceneState.LOCK to ClockAnchor(centerX = 0.36f, centerY = 0.155f, scale = 0.62f),
        SceneState.HOME to ClockAnchor(centerX = 0.42f, centerY = 0.105f, scale = 0.46f, alpha = 0f),
    )

    /** 照片类样式的时钟三态锚点。 */
    private val photoClockAnchors = sailClockAnchors
    private val superClockAnchors = sailClockAnchors +
        (SceneState.AOD to ClockAnchor(centerX = 0.5f, centerY = 0.235f, scale = 0.83f))

    /** 手绘：花与时钟按官方版式紧贴竖排（画布在上、时钟在下），展开后与锁屏同位。 */
    private val handPaintClockAnchors = mapOf(
        SceneState.AOD to ClockAnchor(
            centerX = 0.50f,
            centerY = HandPaintLayout.CLOCK_CENTER_Y,
            scale = HandPaintLayout.CLOCK_SCALE,
        ),
        SceneState.LOCK to ClockAnchor(centerX = 0.36f, centerY = 0.155f, scale = 0.62f),
        SceneState.HOME to ClockAnchor(centerX = 0.42f, centerY = 0.105f, scale = 0.46f, alpha = 0f),
    )

    /**
     * 人像绘影：AOD 时钟按官方左上布局（20dp / 93dp），锁屏与桌面沿用标准位。
     *
     * 字号 0.53 ≈ 54dp / (1080 短边 × 0.26)，与 `PortraitSource.TIME_TEXT_SIZE_DP` 同源。
     */
    private val portraitClockAnchors = mapOf(
        SceneState.AOD to ClockAnchor(centerX = 0.223f, centerY = 0.147f, scale = 0.53f),
        SceneState.LOCK to ClockAnchor(centerX = 0.36f, centerY = 0.155f, scale = 0.62f),
        SceneState.HOME to ClockAnchor(centerX = 0.42f, centerY = 0.105f, scale = 0.46f, alpha = 0f),
    )

    fun photoOf(styleId: String): PhotoStyle? = when (styleId) {
        AodStyleCatalog.ID_LEAVE_LIGHT -> PhotoStyleMotion.byId(1)
        AodStyleCatalog.ID_STARMOON -> PhotoStyleMotion.byId(2)
        AodStyleCatalog.ID_DOOR -> PhotoStyleMotion.byId(3)
        AodStyleCatalog.ID_MOUNTAIN -> PhotoStyleMotion.byId(4)
        AodStyleCatalog.ID_GALAXY -> PhotoStyleMotion.byId(5)
        else -> null
    }

    fun durationOf(styleId: String, edge: TransitionEdge): Long {
        if (styleId == AodStyleCatalog.ID_SAIL) return SailLensMotion.durationMs(edge)
        if (styleId == AodStyleCatalog.ID_FULLSCREEN) return FullAodMotion.durationMs(edge)
        if (styleId == AodStyleCatalog.ID_PORTRAIT) {
            if (HomeTransitionOverride.governs(edge)) return PortraitSource.TRANSITION_MS
            return SystemSceneMotion.durationOf(edge)
        }
        if (handPaintOf(styleId) > 0) return SystemSceneMotion.durationOf(edge)
        val photo = photoOf(styleId) ?: return SystemSceneMotion.durationOf(edge)
        return PhotoStyleMotion.durationMs(photo, edge)
    }

    /** 桌面过渡接管时用选项时长，否则按样式真值；作用域与判定走共用策略件。 */
    fun durationOf(styleId: String, edge: TransitionEdge, settings: EffectSettings): Long {
        val override = HomeTransitionOverride.durationMs(edge, settings)
        if (override > 0L) return override
        return durationOf(styleId, edge)
    }

    /**
     * 预览自播时长：锁屏↔桌面两条边真机由系统泵按系统时长驱动，预览无泵必须同口径。
     *
     * 样式时长（如启航款 3840）是真机无泵时的兜底；预览照它自播会把内容层拉成慢动作。
     * 锁屏→桌面在真机由解锁动画驱动，时长与三态转场表值不同，预览按解锁动画时长播。
     */
    fun previewDurationOf(styleId: String, edge: TransitionEdge, settings: EffectSettings): Long {
        val override = HomeTransitionOverride.durationMs(edge, settings)
        if (override > 0L) return override
        if (styleId == AodStyleCatalog.ID_PORTRAIT && HomeTransitionOverride.governs(edge)) {
            return PortraitSource.TRANSITION_MS
        }
        if (HomeTransitionOverride.governs(edge)) {
            if (edge == TransitionEdge.LOCK_TO_HOME) return SystemSceneMotion.SYSTEM_UNLOCK_MS
            return SystemSceneMotion.durationOf(edge)
        }
        return durationOf(styleId, edge)
    }

    /** 手绘款号：增强版完整重放，轨迹运行时从设备息屏应用取。 */
    fun handPaintOf(styleId: String): Int =
        if (styleId == AodStyleCatalog.ID_HANDPAINT) HandPaintSource.DEFAULT_STYLE else 0

    fun forStyle(styleId: String): AodSceneSpec? {
        if (styleId == AodStyleCatalog.ID_SAIL) {
            return AodSceneSpec(
                sailContract, sailClockAnchors, lens = true,
                contentAnchor = ContentAnchor(0.50f, 0.435f),
            )
        }
        if (styleId == AodStyleCatalog.ID_PORTRAIT) {
            return AodSceneSpec(
                contract = SceneContract("aod.portrait"),
                clockAnchors = portraitClockAnchors,
                portrait = true,
            )
        }
        val handPaint = handPaintOf(styleId)
        if (handPaint > 0) {
            return AodSceneSpec(
                contract = SceneContract("aod.handpaint.$handPaint"),
                clockAnchors = handPaintClockAnchors,
                handPaintStyle = handPaint,
            )
        }
        val superScene = Scene3DKind.fromStyle(styleId)
        if (styleId == AodStyleCatalog.ID_WALLPAPER || superScene != null) {
            return AodSceneSpec(
                contract = SceneContract(superScene?.styleId ?: "aod.scene.wallpaper"),
                clockAnchors = if (superScene == null) sailClockAnchors else superClockAnchors,
                contentAnchor = ContentAnchor(0.50f, 0.435f),
                moon = true,
                superScene = superScene,
            )
        }
        val photo = photoOf(styleId) ?: return null
        return AodSceneSpec(
            contract = SceneContract("aod.photo.${photo.folder}"),
            clockAnchors = photoClockAnchors,
            photo = photo,
            contentAnchor = ContentAnchor(0.50f, 0.435f),
        )
    }
}
