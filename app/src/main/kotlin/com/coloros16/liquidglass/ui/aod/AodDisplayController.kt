package com.coloros16.liquidglass.ui.aod

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.ClockSource
import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SceneTimeline
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionClock
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.WallpaperAccessPolicy
import com.coloros16.liquidglass.engine.AodWallpaperImages
import com.coloros16.liquidglass.provider.AodPhotoChannel
import com.coloros16.liquidglass.engine.effect.EffectSettings
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.ElementLayout
import com.coloros16.liquidglass.engine.edit.ElementOffset
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.config.ElementOffsetStore
import com.coloros16.liquidglass.engine.to
import com.coloros16.liquidglass.engine.transitionEdgeOf
import com.coloros16.liquidglass.log.Lg
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt

/** 预览读取系统壁纸的图片权限请求码。 */
const val REQ_WALLPAPER_MEDIA = 4101

/** 显示设置：引擎驱动预览、六边直连、长按逐帧、样式草稿与三钮抽屉。 */
class AodDisplayController(
    private val context: Context,
    private val root: View,
    private val localPrefs: SharedPreferences,
    private val readString: (String, String) -> String,
    private val readBoolean: (String, Boolean) -> Boolean,
    private val writeString: (String, String) -> Unit,
    private val writeBoolean: (String, Boolean) -> Unit,
    private val bindingMissing: () -> Boolean,
    private val applyProfile: (String, String?, String) -> Unit,
    private val close: () -> Unit,
    private val readSettings: () -> com.coloros16.liquidglass.engine.effect.EffectSettings,
    private val writeSettings: (com.coloros16.liquidglass.engine.effect.EffectSettings) -> Unit,
    private val readLayout: (com.coloros16.liquidglass.engine.edit.EditSurface) -> com.coloros16.liquidglass.engine.edit.LockLayoutSettings,
    private val writeLayout: (com.coloros16.liquidglass.engine.edit.EditSurface, com.coloros16.liquidglass.engine.edit.LockLayoutSettings) -> Unit,
    private val pickPhoto: ((frame: Boolean) -> Unit)? = null,
    private val pickWallpaper: ((SceneState) -> Unit)? = null,
    /** 面板内跳独立页（编辑画布）：先关面板再压屏，null 时只记日志不跳。 */
    private val openScreen: ((String) -> Unit)? = null,
    /** 元素布局偏移落盘（本地权威 + 框架同步由宿主实现）。 */
    private val writeElementOffset: (EditSurface, String, String, ElementOffset) -> Unit =
        { _, _, _, _ -> },
) : AodStateBar.Listener {

    private companion object {
        const val TAG = "LgAodUi"
        const val AOD_OPEN_DELAY_MS = 150L
    }

    private val density = context.resources.displayMetrics.density
    private val ink100 = context.getColor(R.color.lg_ink_100)
    private val ink300 = context.getColor(R.color.lg_ink_300)
    private val ink400 = context.getColor(R.color.lg_ink_400)

    private val clock = TransitionClock()
    private val defaultHint = context.getString(R.string.settings_aod_page_hint)
    private val store = AodConfigStore(localPrefs)

    private lateinit var preview: AodPreviewView
    private lateinit var bar: AodStateBar
    private lateinit var hint: TextView
    private lateinit var badge: TextView
    private lateinit var apply: TextView
    private lateinit var cancel: TextView
    private lateinit var header: TextView
    private lateinit var dockBar: LinearLayout
    private lateinit var elementOverlay: ElementLayoutOverlayView

    private var bound = false
    private var dockKey: String? = null
    private var elementEdit = false
    private var elementSurface = EditSurface.AOD
    private var elementOffsets: Map<String, ElementOffset> = emptyMap()
    private var elementEntryOffsets: Map<String, ElementOffset> = emptyMap()
    private var elementSpecs: List<com.coloros16.liquidglass.engine.edit.ElementSpec> = emptyList()
    private var settingsSheet: BottomSheetDialog? = null
    private var settingsPanel: AodSettingsController? = null
    private var editPanel: AodInlineEditPanel? = null
    private var scene3dActive = false
    private var scene3dCheckedAt = 0L
    private val gyroPresent: Boolean by lazy {
        context.getSystemService(android.hardware.SensorManager::class.java)
            ?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null
    }
    private var current = SceneState.AOD
    private var draftId = Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
    private var appliedId = Prefs.DEFAULT_ALIVE_AOD_STYLE_ID
    private var draftConfigId: String? = null
    private var draftSketch = ""
    private var pendingGreeting: String? = null
    private var appliedConfigId: String? = null
    private var appliedEnabled = false
    private var wallpaperLoaded = false
    private var loadedImages: AodWallpaperImages? = null
    private var imageRequest = 0
    private var wallpaperAccessRequested = false
    private var wallpaperUnreadableNotified = false
    private var playing = false
    private var scrub = false
    private var frameScheduled = false
    private var scrubP = 0f
    private var settling = false
    private var queuedTarget: SceneState? = null
    private var heldEdge: TransitionEdge? = null
    private var settleFrom = 0f
    private var settleTo = 0f
    private var settleStartMs = 0L
    private var settleScheduled = false

    private val settleCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            settleScheduled = false
            if (!settling || !preview.isAttachedToWindow) {
                settling = false
                return
            }
            val k = ((frameTimeNanos / 1_000_000L - settleStartMs) / 180f).coerceIn(0f, 1f)
            val eased = 1f - (1f - k) * (1f - k)
            val p = settleFrom + (settleTo - settleFrom) * eased
            scrubP = p
            renderScrubPosition(p)
            bar.setScrubT(p)
            if (k >= 1f) {
                settling = false
                finishScrub(settleTo)
            } else {
                settleScheduled = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameScheduled = false
            if (!preview.isAttachedToWindow) {
                playing = false
                bar.setInteractive(true)
                return
            }
            if (clock.advance()) {
                frameScheduled = true
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                playing = false
                bar.interruptDragEnabled = false
                bar.setInteractive(true)
                bar.setActive(indexOf(current))
                preview.render(current, null, 0f)
                val next = queuedTarget
                queuedTarget = null
                if (next != null) onTap(indexOf(next))
            }
        }
    }

    fun bind() {
        if (bound) {
            refresh()
            return
        }
        preview = root.findViewById(R.id.aodPreview)
            ?: return missing("aodPreview")
        bar = root.findViewById(R.id.aodStateBar)
            ?: return missing("aodStateBar")
        hint = root.findViewById(R.id.aodHint)
            ?: return missing("aodHint")
        badge = root.findViewById(R.id.aodScrubBadge)
            ?: return missing("aodScrubBadge")
        apply = root.findViewById(R.id.aodApply)
            ?: return missing("aodApply")
        cancel = root.findViewById(R.id.aodCancel)
            ?: return missing("aodCancel")
        header = root.findViewById(R.id.aodHeaderLabel)
            ?: return missing("aodHeaderLabel")
        dockBar = root.findViewById(R.id.aodDockBar)
            ?: return missing("aodDockBar")
        elementOverlay = root.findViewById(R.id.aodElementOverlay)
            ?: return missing("aodElementOverlay")
        elementOverlay.listener = object : ElementLayoutOverlayView.Listener {
            override fun onElementSelected(id: String) {
                dockKey = null
                rebuildDock()
            }

            override fun onElementMoved(id: String, offset: ElementOffset) {
                elementOffsets = elementOffsets + (id to offset)
                preview.setElementOffsetsOverride(elementOffsets)
            }

            override fun onElementMoveEnded(id: String, offset: ElementOffset) {
                elementOffsets = elementOffsets + (id to offset)
                writeElementOffset(elementSurface, draftId, id, offset)
                Lg.i(TAG, "element move surface=$elementSurface style=$draftId id=$id dx=${offset.dx} dy=${offset.dy}")
            }
        }

        bound = true
        appliedConfigId = localPrefs.getString(Prefs.KEY_ALIVE_AOD_CONFIG_ID, null)
        appliedId = styleOf(
            AodStyleSelection.resolve(
                appliedConfigId,
                { store.find(it)?.styleId },
                readString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID),
            ),
        ).id
        draftId = appliedId
        draftConfigId = appliedConfigId
        draftSketch = appliedSketch()
        appliedEnabled = readBoolean(Prefs.KEY_ALIVE_AOD_STYLE, Prefs.DEFAULT_ALIVE_AOD_STYLE)

        preview.setSketch(draftSketch)
        preview.greetingPainter.set(currentGreeting())
        preview.style = styleOf(draftId)
        bar.listener = this
        bar.setActive(0)
        clock.subscribe { edge, _, t, _, _ ->
            preview.render(current, edge, t)
            if (scrub && edge != null) {
                badge.text = edgeText(edge, t)
            }
        }

        cancel.setOnClickListener { if (elementEdit) exitElementEdit(revert = true) else cancelDraft() }
        apply.setOnClickListener { if (elementEdit) exitElementEdit() else applyDraft() }
        rebuildDock()
        bindInlineEdit()

        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                settling = false
                bar.interruptDragEnabled = false
                heldEdge = null
                queuedTarget = null
                if (settleScheduled) {
                    Choreographer.getInstance().removeFrameCallback(settleCallback)
                    settleScheduled = false
                }
                if (playing) {
                    playing = false
                    clock.pause()
                    bar.setInteractive(true)
                }
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                frameScheduled = false
                preview.render(current, null, 0f)
            }
        })

        loadWallpaper()
        updateUi()
        Lg.i(TAG, "bind style=$draftId applied=$appliedId config=$appliedConfigId enabled=$appliedEnabled")
    }

    fun refresh() {
        if (!bound) return
        val newConfigId = localPrefs.getString(Prefs.KEY_ALIVE_AOD_CONFIG_ID, null)
        val newApplied = store.find(newConfigId)?.styleId
            ?: styleOf(readString(Prefs.KEY_ALIVE_AOD_STYLE_ID, Prefs.DEFAULT_ALIVE_AOD_STYLE_ID)).id
        val wasClean = draftId == appliedId && draftConfigId == appliedConfigId && pendingGreeting == null
        appliedId = newApplied
        appliedConfigId = newConfigId
        if (wasClean) {
            draftId = newApplied
            draftConfigId = newConfigId
            draftSketch = appliedSketch()
        }
        appliedEnabled = readBoolean(Prefs.KEY_ALIVE_AOD_STYLE, Prefs.DEFAULT_ALIVE_AOD_STYLE)
        updateUi()
    }

    /** 外部改了配置（如照片导入完成）后刷新已打开的设置面板清单，否则「清除图片」行不会出现。 */
    fun refreshSettingsPanel() {
        settingsPanel?.refresh()
    }

    override fun onTap(index: Int) {
        val target = SceneState.values().getOrNull(index) ?: return
        if (settling) {
            settleFrom = scrubP
            val endpoint = scrubLanding(target, scrubP)
            queuedTarget = target.takeIf { it != endpoint }
            settleTo = SceneTimeline.anchor(endpoint)
            settleStartMs = System.nanoTime() / 1_000_000L
            Lg.i(TAG, "scrub-interrupt target=$target p=$scrubP")
            return
        }
        if (scrub) return
        if (playing) {
            val active = clock.state()
            val edge = active.edge ?: return
            val endpoint = when (target) {
                edge.from, edge.to -> target
                else -> if (active.t < 0.5f) edge.from else edge.to
            }
            queuedTarget = target.takeIf { it != endpoint }
            val end = if (endpoint == edge.to) 1f else 0f
            Lg.i(TAG, "play-interrupt edge=$edge t=${active.t} to=$end target=$target")
            startPlayback(edge, endpoint, active.t, end, 0L)
            return
        }
        val edge = transitionEdgeOf(current, target) ?: return
        val delay = if (current == SceneState.AOD) AOD_OPEN_DELAY_MS else 0L
        startPlayback(edge, target, 0f, 1f, delay)
    }

    private fun startPlayback(edge: TransitionEdge, target: SceneState, from: Float, to: Float, delay: Long) {
        current = target
        bar.setActive(indexOf(target))
        rebuildDock()
        playing = true
        bar.interruptDragEnabled = true
        val effects = EffectSettings.parse(readString(Prefs.KEY_EFFECT_CONFIG, ""))
        val edgeMs = AodSceneCatalog.previewDurationOf(draftId, edge, effects)
        preview.playbackEdgeMs = edgeMs
        preview.playbackStartMs = SystemClock.uptimeMillis()
        clock.play(edge, edgeMs, from, ClockSource.PREVIEW, delay, to)
        scheduleFrame()
        Lg.i(TAG, "play edge=$edge target=$target delay=$delay dur=$edgeMs from=$from to=$to")
    }

    override fun onScrubStart() {
        val resuming = settling
        if (resuming) {
            queuedTarget = null
            settling = false
            Choreographer.getInstance().removeFrameCallback(settleCallback)
            settleScheduled = false
        }
        val active = if (playing) clock.state() else null
        val activeEdge = active?.edge
        if (active != null && activeEdge != null) {
            playing = false
            queuedTarget = null
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            frameScheduled = false
            clock.pause()
            heldEdge = activeEdge
            // 拖动接管后按 t 求值；留着起播时刻会让离场侧继续吃墙钟、手指拖动无效
            preview.playbackStartMs = 0L
            scrubP = SceneTimeline.uOf(activeEdge, active.t, current, com.coloros16.liquidglass.engine.Easing.LINEAR)
            Lg.i(TAG, "scrub-interrupt edge=$activeEdge t=${active.t} p=$scrubP")
        } else if (!resuming) {
            heldEdge = null
            preview.playbackEdgeMs = 0L
            preview.playbackStartMs = 0L
            scrubP = SceneTimeline.anchor(current)
            preview.beginScrub(scrubP)
        }
        scrub = true
        bar.setScrub(true, scrubP)
        if (activeEdge != null || resuming) bar.keepScrubPositionAtTouch()
        badge.visibility = View.VISIBLE
        badge.text = scrubLabel(scrubP)
        hint.text = context.getString(R.string.settings_aod_scrub_hint)
        Lg.i(TAG, "scrub start p=$scrubP")
    }

    private fun renderScrubPosition(p: Float) {
        val held = heldEdge
        if (held != null) {
            val from = SceneTimeline.anchor(held.from)
            val to = SceneTimeline.anchor(held.to)
            val t = (p - from) / (to - from)
            if (t in 0f..1f) {
                preview.render(held.to, held, t)
                return
            }
            heldEdge = null
            preview.playbackEdgeMs = 0L
            preview.playbackStartMs = 0L
            preview.beginScrub(if (t < 0f) from else to)
        }
        preview.renderScrub(p)
    }

    override fun onScrubMove(p: Float) {
        if (!scrub || settling) return
        scrubP = p.coerceIn(0f, 1f)
        renderScrubPosition(scrubP)
        bar.setScrubT(scrubP)
        bar.setActive(indexOf(nearestState(scrubP)))
        badge.text = scrubLabel(scrubP)
    }

    override fun onScrubEnd(p: Float) {
        if (!scrub) return
        val target = scrubLanding(nearestState(p), p)
        val targetP = SceneTimeline.anchor(target)
        if (kotlin.math.abs(targetP - p) < 0.002f) {
            scrub = false
            current = target
            finishScrub(targetP)
            return
        }
        settling = true
        bar.interruptDragEnabled = true
        settleFrom = p
        settleTo = targetP
        settleStartMs = System.nanoTime() / 1_000_000L
        if (!settleScheduled) {
            settleScheduled = true
            Choreographer.getInstance().postFrameCallback(settleCallback)
        }
        Lg.i(TAG, "scrub settle p=$p target=$target")
    }

    /** 收尾：落位到最近态；拖动结束与补间收尾共用。 */
    private fun finishScrub(targetP: Float) {
        val target = nearestState(targetP)
        scrub = false
        settling = false
        heldEdge = null
        bar.interruptDragEnabled = false
        current = target
        rebuildDock()
        preview.render(target, null, 0f)
        bar.setScrub(false, 0f)
        bar.setActive(indexOf(target))
        badge.visibility = View.GONE
        hint.text = defaultHint
        Lg.i(TAG, "scrub end p=$targetP state=$target")
        val next = queuedTarget
        queuedTarget = null
        if (next != null) onTap(indexOf(next))
    }

    private fun scrubLanding(requested: SceneState, progress: Float): SceneState {
        val held = heldEdge ?: return requested
        if (requested == held.from || requested == held.to) return requested
        val from = SceneTimeline.anchor(held.from)
        val to = SceneTimeline.anchor(held.to)
        return if (kotlin.math.abs(from - progress) <= kotlin.math.abs(to - progress)) held.from else held.to
    }

    /** 整轨最近锚点：0.25 / 0.75 为分界，松手吸附。 */
    private fun nearestState(p: Float): SceneState = when {
        p < 0.25f -> SceneState.AOD
        p < 0.75f -> SceneState.LOCK
        else -> SceneState.HOME
    }

    /** 徽标文案：整轨位置 → 当前段 + 段内百分比。 */
    private fun scrubLabel(p: Float): String {
        val edge = SceneTimeline.edgeAt(p)
        val t = if (p >= 1f) 1f else SceneTimeline.localT(p)
        return edgeText(edge, t)
    }

    private fun scheduleFrame() {
        if (frameScheduled) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun updateUi() {
        if (elementEdit) exitElementEdit()
        refreshWallpapersIfChanged()
        val style = styleOf(draftId)
        preview.setSketch(draftSketch)
        preview.greetingPainter.set(currentGreeting())
        preview.style = style
        preview.useSystemWallpaper = readBoolean(
            Prefs.KEY_ALIVE_AOD_WALLPAPER,
            Prefs.DEFAULT_ALIVE_AOD_WALLPAPER,
        )
        val effects = EffectSettings.parse(readString(Prefs.KEY_EFFECT_CONFIG, ""))
        val resolved = com.coloros16.liquidglass.engine.effect.EffectResolver.resolve(
            effects,
            com.coloros16.liquidglass.engine.effect.EffectCapabilities(
                hasGyro = gyroPresent,
                panoramaAodActive = com.coloros16.liquidglass.engine.effect.panoramaAodActiveOf(draftId),
                photoSceneAvailable = false,
                scene3dActive = scene3dNow(),
            ),
        )
        preview.lockWallpaperEffect = resolved.lockWallpaper.effectiveId
        preview.lockSpecialEffect = resolved.lockSpecial.effectiveId
        preview.lockWallpaperIntensity =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.LOCK_WP_INTENSITY) / 100f
        preview.lockWallpaperBlur =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.LOCK_WP_BLUR) / 100f
        preview.lockSpecialIntensity =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.LOCK_SP_INTENSITY) / 100f
        preview.lockSpecialArea = effects.specialArea
        preview.liquidRefraction = effects.liquidRefraction
        preview.effectMaskText = readString(Prefs.KEY_EFFECT_SPECIAL_MASK, "").ifBlank { null }
        preview.effectPatternText = readString(Prefs.KEY_EFFECT_SPECIAL_PATTERN, "").ifBlank { null }
        preview.aodGlassWeak = effects.aodGlassWeak
        preview.lockGlassWeak = effects.lockGlassWeak
        preview.lockSpecialGyroGain =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.LOCK_SP_GYRO_GAIN) / 100f
        preview.framePair = effects.aodFramePair
        preview.frameCropX = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_FRAME_X) / 100f
        preview.frameCropY = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_FRAME_Y) / 100f
        preview.frameCropSize = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_FRAME_SIZE) / 100f
        preview.frameCropAngle = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_FRAME_ANGLE)
        preview.allowAodDynamic = readBoolean(
            Prefs.KEY_EFFECT_ALLOW_AOD_DYNAMIC,
            Prefs.DEFAULT_EFFECT_ALLOW_AOD_DYNAMIC,
        )
        preview.aodAlwaysPlay = effects.aodAlwaysPlay
        preview.aodInfoBattery = effects.aodInfoBattery
        preview.aodSceneInfo = effects.aodSceneInfo
        preview.aodClockHidden = readBoolean(
            Prefs.KEY_AOD_CLOCK_HIDDEN,
            Prefs.DEFAULT_AOD_CLOCK_HIDDEN,
        )
        preview.aodColorMix = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_COLOR_MIX)
        preview.aodRotateSpeed = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_ROTATE_SPEED)
        preview.aodPhotoTilt = effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.AOD_PHOTO_TILT)
        preview.homeTransition = resolved.homeTransition.effectiveId
        preview.homeTransitionDurationMs =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.HOME_TRANSITION_DURATION)
        preview.homeIconEffect = resolved.homeIcon.effectiveId
        preview.homeIconDurationMs =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.HOME_ICON_DURATION)
        preview.homeIconTravelPercent =
            effects.param(com.coloros16.liquidglass.engine.effect.EffectParams.HOME_ICON_TRAVEL)
        val profile = draftWallpaper()
        preview.wallpaperSourceOverride = profile.source
        profile.bind(effects)
        loadFramePhoto(effects.aodFramePhoto)
        loadStylePhoto(effects.aodPhoto)
        header.text = context.getString(style.nameRes)
        bar.setActive(indexOf(current))
        rebuildDock()
        val dirty = draftId != appliedId || draftConfigId != appliedConfigId || pendingGreeting != null
        val canApply = dirty || !appliedEnabled || missingWallpaper()
        apply.isEnabled = canApply
        apply.alpha = if (canApply) 1f else 0.45f
        cancel.isEnabled = true
        cancel.alpha = 1f
        preview.render(current, null, 0f)
    }

    private fun applyDraft() {
        val configId = draftConfigId
        pendingGreeting?.let { if (configId != null) store.setGreeting(configId, it) }
        pendingGreeting = null
        applyProfile(draftId, configId, draftSketch)
        appliedId = draftId
        appliedConfigId = configId
        appliedEnabled = true
        updateUi()
        toast(context.getString(R.string.settings_aod_applied))
        Lg.i(TAG, "apply style=$draftId config=$configId")
        close()
    }

    private fun cancelDraft() {
        pendingGreeting = null
        draftId = appliedId
        draftConfigId = appliedConfigId
        draftSketch = appliedSketch()
        updateUi()
        toast(context.getString(R.string.settings_aod_restored))
        Lg.i(TAG, "cancel draft -> $appliedId config=$appliedConfigId")
        close()
    }

    private fun showStyleSheet() {
        val configs = store.list()
        AodStyleSheet(
            context = context,
            recentConfigs = configs,
            selectedConfigId = draftConfigId,
            onPickConfig = { config -> pickConfig(config) },
            onPickTemplate = { style -> pickTemplate(style) },
            onImport = { toast(context.getString(R.string.settings_aod_import_unavailable)) },
        ).show()
        Lg.i(TAG, "style sheet open configs=${configs.size} selected=$draftConfigId")
    }

    private fun pickConfig(config: AodConfig) {
        pendingGreeting = null
        draftId = config.styleId
        draftConfigId = config.id
        draftSketch = config.sketch
        updateUi()
        if (draftId == AodStyleCatalog.ID_TEXT || draftId == AodStyleCatalog.ID_HANDPAINT || draftId == AodStyleCatalog.ID_GALAXY ||
            com.coloros16.liquidglass.engine.Scene3DKind.fromStyle(draftId) != null) onTap(SceneState.AOD.ordinal)
        Lg.i(TAG, "pick config=${config.id} style=$draftId")
    }

    private fun appliedSketch(): String {
        if (appliedId != AodStyleCatalog.ID_HANDPAINT) return ""
        return store.find(appliedConfigId)?.sketch ?: readString(Prefs.KEY_ALIVE_AOD_SKETCH, "")
    }

    // 保存为独立草稿，应用前保留当前生效的原图。
    private fun editSketch(initial: String) {
        AodSketchPad(context, initial).show { value ->
            val style = styleOf(AodStyleCatalog.ID_HANDPAINT)
            if (value != initial || draftId != style.id || draftConfigId == null) {
                pickConfig(store.add(style.id, nextConfigName(style), value))
            } else {
                onTap(SceneState.AOD.ordinal)
            }
            Lg.i(TAG, "sketch saved config=$draftConfigId size=${value.length}")
        }
    }

    private fun currentGreeting(): String {
        if (draftId != AodStyleCatalog.ID_TEXT) return ""
        return pendingGreeting ?: store.find(draftConfigId)?.greeting
            ?: readString(Prefs.KEY_ALIVE_AOD_GREETING, "")
    }

    private fun editGreeting(newTemplate: Boolean) {
        val style = styleOf(AodStyleCatalog.ID_TEXT)
        val initial = if (newTemplate) "" else currentGreeting()
        editAodGreeting(context, initial) { value ->
            if (newTemplate || draftConfigId == null) {
                pickConfig(store.add(style.id, nextConfigName(style), greeting = value))
            } else {
                pendingGreeting = value.takeUnless { it == store.find(draftConfigId)?.greeting }
                updateUi()
                preview.invalidate()
            }
            Lg.i(TAG, "greeting edited length=${value.length}")
        }
    }

    private fun pickTemplate(style: AodStyle) {
        if (style.id == AodStyleCatalog.ID_TEXT) {
            editGreeting(newTemplate = true)
            return
        }
        if (style.id == AodStyleCatalog.ID_HANDPAINT) {
            editSketch("")
            return
        }
        if (com.coloros16.liquidglass.engine.Scene3DKind.fromStyle(style.id) != null) {
            store.list().firstOrNull { it.styleId == style.id }?.let {
                pickConfig(it)
                return
            }
        }
        val name = nextConfigName(style)
        val config = store.add(style.id, name, template = true)
        pickConfig(config)
        Lg.i(TAG, "pick template=${style.id} new config=${config.id} name=$name")
    }

    private fun nextConfigName(style: AodStyle): String {
        val configs = store.list()
        val base = context.getString(style.nameRes)
        var index = configs.count { it.styleId == style.id } + 1
        while (configs.any { it.name == "$base $index" }) index++
        return "$base $index"
    }

    /** 预览手机框内联编辑：布局配置注入 + 手势回调 → 底部抽屉面板。 */
    private fun bindInlineEdit() {
        val delegate = preview.edit
        delegate.anchorOf = { state ->
            val a = sceneSpecAnchor(state)
            a.centerX to a.centerY
        }
        delegate.anchorScaleOf = { state -> sceneSpecAnchor(state).scale }
        delegate.lockSettings = readLayout(com.coloros16.liquidglass.engine.edit.EditSurface.LOCK)
        delegate.aodSettings = readLayout(com.coloros16.liquidglass.engine.edit.EditSurface.AOD)
        // 预览页只读：时钟编辑迁到「元素布局」编辑态，旧内联拖拽不再上岗
        delegate.interactive = false
        delegate.listener = object : AodPreviewEditDelegate.Listener {
            override fun onClockTapped() {
                editPanel?.showClockPanel(currentLayout() ?: return)
            }

            override fun onWidgetHold(typeId: String) {
                editPanel?.showWidgetMenu(typeId, currentLayout() ?: return)
            }

            override fun onWidgetTapped(typeId: String) {
                editPanel?.showWidgetMenu(typeId, currentLayout() ?: return)
            }

            override fun onPillTapped(typeId: String) {
                editPanel?.showPillPanel(typeId, currentLayout() ?: return)
            }

            override fun onPillSlotTapped(xFrac: Float, yFrac: Float) {
                editPanel?.showPillSlotPanel(xFrac, yFrac, currentLayout() ?: return)
            }

            override fun onLayoutEdited() {
                persistLayout()
            }

            override fun onSelectionChanged(selected: Boolean) {
                if (selected) hint.text = context.getString(R.string.settings_aod_edit_inline_hint)
                else hint.text = defaultHint
            }
        }
        editPanel = AodInlineEditPanel(
            context = context,
            onChanged = {
                persistLayout()
                preview.invalidate()
            },
        )
        Lg.i(TAG, "inline edit bound lock=${delegate.lockSettings != null} aod=${delegate.aodSettings != null}")
    }

    /** 可拖元素：渲染侧已接偏移消费的才放开；其余灰框不可拖。 */
    private fun renderedElements(): Set<String> = setOf(
        ElementLayout.CLOCK,
        ElementLayout.LENS,
        ElementLayout.PAINT,
        ElementLayout.TEXT,
        ElementLayout.PHOTO,
    )

    /**
     * 进入「元素布局」编辑态：只读预览 + 选框拖拽，偏移只叠加不替换场景基值。
     *
     * 与预览共用同一渲染器，避免第二套预览与真机不一致；退出即恢复三态条与底栏。
     */
    private fun enterElementEdit() {
        settingsSheet?.dismiss()
        settingsSheet = null
        if (playing || scrub || settling) {
            toast(context.getString(R.string.settings_aod_element_busy))
            Lg.i(TAG, "element edit skipped busy playing=$playing scrub=$scrub settling=$settling")
            return
        }
        elementSurface = if (current == SceneState.AOD) EditSurface.AOD else EditSurface.LOCK
        elementSpecs = ElementLayout.elements(elementSurface, draftId)
        elementOffsets = elementSpecs.associate {
            it.id to ElementOffsetStore.read(localPrefs, elementSurface, draftId, it.id)
        }
        elementEntryOffsets = elementOffsets
        elementOverlay.surface = elementSurface
        elementOverlay.enabledIds = renderedElements()
        elementOverlay.contentRect = RectF().also { preview.phoneBounds(it) }
        elementOverlay.baseCenter = { id -> elementBaseCenter(id) }
        elementOverlay.setSpecs(elementSpecs, elementOffsets)
        elementOverlay.visibility = View.VISIBLE
        preview.setElementOffsetsOverride(elementOffsets)
        elementEdit = true
        header.text = context.getString(R.string.settings_aod_element_title)
        hint.text = context.getString(R.string.settings_aod_element_hint)
        apply.text = context.getString(R.string.settings_aod_element_done)
        apply.isEnabled = true
        apply.alpha = 1f
        bar.visibility = View.GONE
        rebuildDock()
        Lg.i(
            TAG,
            "element edit enter surface=$elementSurface style=$draftId " +
                "elements=${elementSpecs.map { it.id }} enabled=${renderedElements()}",
        )
    }

    /** 退出编辑态：清实时覆盖、恢复三态条与底栏，按落盘值重绘；取消时回滚到进入时快照。 */
    private fun exitElementEdit(revert: Boolean = false) {
        if (!elementEdit) return
        if (revert) {
            for (spec in elementSpecs) {
                val entry = elementEntryOffsets[spec.id] ?: ElementOffset.ZERO
                writeElementOffset(elementSurface, draftId, spec.id, entry)
            }
            Lg.i(TAG, "element edit cancel revert surface=$elementSurface style=$draftId")
        }
        elementEdit = false
        elementOverlay.visibility = View.GONE
        preview.setElementOffsetsOverride(null)
        header.text = context.getString(styleOf(draftId).nameRes)
        hint.text = defaultHint
        apply.text = context.getString(R.string.settings_aod_apply)
        val dirty = draftId != appliedId || draftConfigId != appliedConfigId || pendingGreeting != null
        val canApply = dirty || !appliedEnabled || missingWallpaper()
        apply.isEnabled = canApply
        apply.alpha = if (canApply) 1f else 0.45f
        bar.visibility = View.VISIBLE
        rebuildDock()
        preview.render(current, null, 0f)
        Lg.i(TAG, "element edit exit surface=$elementSurface style=$draftId")
    }

    /** 选框几何取真实基值：与预览绘制同源（时钟=配置叠加锚点的绘制中心，镜片=世界层圆心）。 */
    private fun elementBaseCenter(id: String): Pair<Float, Float>? {
        val state = if (elementSurface == EditSurface.AOD) SceneState.AOD else SceneState.LOCK
        return preview.elementBaseCenter(state, id)
    }

    private fun resetSelectedElement() {
        val id = elementOverlay.selectedId ?: return
        val zero = ElementOffset.ZERO
        elementOffsets = elementOffsets + (id to zero)
        elementOverlay.updateOffset(id, zero)
        preview.setElementOffsetsOverride(elementOffsets)
        writeElementOffset(elementSurface, draftId, id, zero)
        Lg.i(TAG, "element reset surface=$elementSurface style=$draftId id=$id")
    }

    /**
     * 场景锚点：场景样式取目录锚点；非场景样式回落绘制缺省位。
     *
     * 非场景锁屏不能给 0.5（那会让锁屏钟压到小组件上），按 drawLock 的缺省位放回上方。
     */
    private fun sceneSpecAnchor(state: SceneState): com.coloros16.liquidglass.engine.ClockAnchor =
        AodSceneCatalog.forStyle(draftId)?.clockAnchors?.get(state)
            ?: when (state) {
                // 无世界契约的款式与 hook / 独立编辑页同源：缺省位取自编辑基线，不另立一套数
                SceneState.AOD -> com.coloros16.liquidglass.engine.ClockAnchorCompose.baseOf(EditSurface.AOD)
                SceneState.LOCK -> com.coloros16.liquidglass.engine.ClockAnchorCompose.baseOf(EditSurface.LOCK)
                SceneState.HOME -> com.coloros16.liquidglass.engine.ClockAnchor(centerX = 0.5f, centerY = 0.5f)
            }

    private fun currentLayout(): com.coloros16.liquidglass.engine.edit.LockLayoutSettings? =
        if (current == SceneState.AOD) preview.edit.aodSettings else preview.edit.lockSettings

    private fun currentSurface(): com.coloros16.liquidglass.engine.edit.EditSurface =
        if (current == SceneState.AOD) com.coloros16.liquidglass.engine.edit.EditSurface.AOD
        else com.coloros16.liquidglass.engine.edit.EditSurface.LOCK

    private fun persistLayout() {
        val layout = currentLayout() ?: return
        writeLayout(currentSurface(), layout)
    }

    /** 3D 场景壁纸判定：动态壁纸服务或场景族息屏样式即视为 3D 场景；按需查询 + TTL 缓存。 */
    private fun scene3dNow(): Boolean {
        if (com.coloros16.liquidglass.engine.effect.StyleFamilyMap.familyOf(draftId) ==
            com.coloros16.liquidglass.engine.effect.EffectFamily.SCENE_3D
        ) return true
        if (loadedImages?.home?.isNotEmpty() == true) return false
        val now = android.os.SystemClock.uptimeMillis()
        if (now - scene3dCheckedAt < 1000L) return scene3dActive
        scene3dCheckedAt = now
        scene3dActive = try {
            WallpaperManager.getInstance(context).wallpaperInfo != null
        } catch (t: Throwable) {
            false
        }
        return scene3dActive
    }

    /**
     * 按当前三态重建圆钮：息屏与锁屏 4（效果/壁纸/样式/其他）+ 布局、桌面 3。
     *
     * 编辑态换成元素 chips + 重置；chip 选中态与选框联动。
     */
    private fun rebuildDock() {
        val showSketch = current == SceneState.AOD && draftId == AodStyleCatalog.ID_HANDPAINT
        val showText = current == SceneState.AOD && draftId == AodStyleCatalog.ID_TEXT
        val key = "$current|$elementEdit|$showSketch|$showText"
        if (!::dockBar.isInitialized || dockKey == key) return
        dockKey = key
        dockBar.removeAllViews()
        if (elementEdit) {
            for (spec in elementSpecs) {
                val enabled = spec.id in renderedElements()
                val selected = spec.id == elementOverlay.selectedId
                val chip = TextView(context).apply {
                    text = spec.label + if (enabled) "" else " · 未接"
                    setTextColor(
                        when {
                            !enabled -> 0x59FFFFFF
                            selected -> 0xFFFFFFFF.toInt()
                            else -> 0xB8FFFFFF.toInt()
                        },
                    )
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dpi(14f), dpi(8f), dpi(14f), dpi(8f))
                    setBackgroundResource(
                        if (selected) R.drawable.bg_aod_apply else R.drawable.bg_aod_float,
                    )
                    isEnabled = enabled
                    isClickable = true
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = dpi(6f); marginEnd = dpi(6f) }
                    setOnClickListener {
                        elementOverlay.selectedId = spec.id
                        dockKey = null
                        rebuildDock()
                    }
                }
                dockBar.addView(chip)
            }
            dockBar.addView(
                TextView(context).apply {
                    text = context.getString(R.string.settings_aod_element_reset)
                    setTextColor(0xB8FFFFFF.toInt())
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dpi(14f), dpi(8f), dpi(14f), dpi(8f))
                    setBackgroundResource(R.drawable.bg_aod_float)
                    isClickable = true
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = dpi(6f); marginEnd = dpi(6f) }
                    setOnClickListener { resetSelectedElement() }
                },
            )
            Lg.i(TAG, "dock rebuilt state=$current mode=elements chips=${elementSpecs.size}")
            return
        }
        val pages = AodSettingsPages.categoriesOf(current) + when {
            showSketch -> listOf("sketch")
            showText -> listOf("greeting")
            else -> emptyList()
        }
        for (pageId in pages) {
            val pad = pageId == "sketch"
            val label = when (pageId) {
                "sketch" -> "画板"
                "greeting" -> context.getString(R.string.aod_greeting_edit)
                else -> context.getString(AodSettingsPages.categoryLabel(pageId))
            }
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setBackgroundResource(R.drawable.bg_aod_dock_press)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    when (pageId) {
                        "sketch" -> editSketch(draftSketch)
                        "greeting" -> editGreeting(newTemplate = false)
                        else -> openCategory(pageId)
                    }
                }
            }
            item.addView(
                android.widget.ImageView(context).apply {
                    setBackgroundResource(R.drawable.bg_aod_dock)
                    setImageResource(when {
                        pad -> R.drawable.ic_row_image
                        pageId == "greeting" -> R.drawable.ic_aod_greeting
                        else -> AodSettingsPages.categoryIcon(pageId)
                    })
                    setColorFilter(0xF2FFFFFF.toInt())
                    setPadding(dpi(10f), dpi(10f), dpi(10f), dpi(10f))
                    contentDescription = label
                },
                LinearLayout.LayoutParams(dpi(40f), dpi(40f)),
            )
            item.addView(
                TextView(context).apply {
                    text = label
                    setTextColor(0xB8FFFFFF.toInt())
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setPadding(0, dpi(5f), 0, 0)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            dockBar.addView(item)
        }
        if (current != SceneState.HOME) {
            val label = context.getString(R.string.settings_aod_element_entry)
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setBackgroundResource(R.drawable.bg_aod_dock_press)
                isClickable = true
                isFocusable = true
                setOnClickListener { enterElementEdit() }
            }
            item.addView(
                android.widget.ImageView(context).apply {
                    setBackgroundResource(R.drawable.bg_aod_dock)
                    setImageResource(R.drawable.ic_row_config)
                    setColorFilter(0xF2FFFFFF.toInt())
                    setPadding(dpi(10f), dpi(10f), dpi(10f), dpi(10f))
                    contentDescription = label
                },
                LinearLayout.LayoutParams(dpi(40f), dpi(40f)),
            )
            item.addView(
                TextView(context).apply {
                    text = label
                    setTextColor(0xB8FFFFFF.toInt())
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setPadding(0, dpi(5f), 0, 0)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            dockBar.addView(item)
        }
        Lg.i(TAG, "dock rebuilt state=$current buttons=${pages.size}")
    }

    /** 圆钮 → 页内面板：设置分类复用声明式清单，样式用模板抽屉，全部不离开本页。 */
    private fun openCategory(pageId: String) {
        settingsSheet?.dismiss()
        settingsSheet = null
        if (pageId == AodSettingsPages.PAGE_AOD_STYLE || pageId == AodSettingsPages.PAGE_LOCK_STYLE) {
            showStyleSheet()
            return
        }
        val page = AodSettingsPages.of(context, pageId, styleId = draftId) ?: return
        val (dialog, content) = buildSheet(
            context.getString(AodSettingsPages.categoryLabel(pageId)),
            stateName(current),
        )
        val panel = ScrollView(context).apply {
            addView(
                LinearLayout(context).apply {
                    id = R.id.aodSettingsContainer
                    orientation = LinearLayout.VERTICAL
                    setPadding(dpi(16f), 0, dpi(16f), dpi(8f))
                },
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        content.addView(
            panel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val controller = AodSettingsController(
            context = context,
            root = panel,
            page = page,
            pickAodStyle = { pickTemplate(styleOf(it)) },
            readSettings = readSettings,
            writeSettings = writeSettings,
            readBool = readBoolean,
            writeBool = writeBoolean,
            readStr = readString,
            writeStr = writeString,
            push = { screenId ->
                val opener = openScreen
                if (opener == null) {
                    Lg.w(TAG, "panel nav no opener screen=$screenId")
                } else {
                    settingsSheet?.dismiss()
                    settingsSheet = null
                    Lg.i(TAG, "panel nav open screen=$screenId")
                    opener(screenId)
                }
            },
            scene3dActive = { scene3dNow() },
            onChanged = { updateUi() },
            styleOverride = draftId,
            editAction = { action ->
                when {
                    action == "widget_picker" -> currentLayout()?.let { editPanel?.showWidgetPicker(it) }
                    else -> Lg.w(TAG, "edit action unknown=$action")
                }
            },
            pickPhoto = pickPhoto,
            pickWallpaper = pickWallpaper,
        )
        controller.bind()
        settingsSheet = dialog
        settingsPanel = controller
        dialog.setOnDismissListener {
            settingsSheet = null
            settingsPanel = null
        }
        dialog.show()
        Lg.i(TAG, "panel open page=$pageId state=$current style=$draftId")
    }

    private var stylePhotoUri: String? = null

    private fun loadStylePhoto(uri: String) {
        if (uri == stylePhotoUri) return
        stylePhotoUri = uri
        if (uri.isBlank() || uri == loadedImages?.lock || uri == loadedImages?.home) {
            preview.stylePhoto = null
            return
        }
        Thread {
            val bitmap = try {
                val parsed = android.net.Uri.parse(uri)
                context.contentResolver.openInputStream(parsed)?.use { stream ->
                    android.graphics.BitmapFactory.decodeStream(stream)
                }
            } catch (t: Throwable) {
                Lg.w(TAG, "style photo load failed ${t.javaClass.simpleName}: ${t.message}")
                null
            }
            if (bitmap != null) {
                preview.post { if (stylePhotoUri == uri) preview.stylePhoto = bitmap }
            }
        }.apply { name = "aod-style-photo"; isDaemon = true }.start()
    }

    private var framePhotoUri: String? = null

    private fun loadFramePhoto(uri: String) {
        if (uri == framePhotoUri) return
        framePhotoUri = uri
        if (uri.isBlank()) {
            preview.framePhoto = null
            return
        }
        Thread {
            val bitmap = try {
                if (uri == "sakura") {
                    context.assets.open("aod/examples/sakura-color.jpg").use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream)
                    }
                } else {
                    val parsed = android.net.Uri.parse(uri)
                    context.contentResolver.openInputStream(parsed)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream)
                    }
                }
            } catch (t: Throwable) {
                Lg.w(TAG, "frame photo load failed ${t.javaClass.simpleName}: ${t.message}")
                null
            }
            if (bitmap != null) {
                preview.post { preview.framePhoto = bitmap }
            }
        }.apply { name = "aod-frame-photo"; isDaemon = true }.start()
    }

    internal fun onImageApplied(record: AodConfig) {
        draftId = record.styleId
        draftConfigId = record.id
        draftSketch = record.sketch
        refresh()
        refreshSettingsPanel()
    }

    internal fun targetConfig(): String? = draftConfigId
    internal fun targetStyle(): String = draftId

    private fun draftWallpaper() = store.forStyle(
        draftId, if (draftConfigId == appliedConfigId) store.current() else store.profile(draftConfigId),
    )

    private fun missingWallpaper(): Boolean {
        if (com.coloros16.liquidglass.engine.Scene3DKind.fromStyle(draftId) != null) return bindingMissing()
        if (com.coloros16.liquidglass.engine.PresetBackdrop.of(draftId) == null) return false
        return draftWallpaper().resolved() != store.current().resolved() || bindingMissing()
    }

    private fun imageSources(): AodWallpaperImages {
        return draftWallpaper().resolved()
    }

    private fun loadWallpaper() {
        if (wallpaperLoaded) return
        wallpaperLoaded = true
        val images = imageSources()
        if (loadedImages != null && loadedImages != images) preview.setWallpapers(null, null, images)
        loadedImages = images
        val request = ++imageRequest
        Thread {
            val set = readWallpapers(images)
            preview.post {
                if (request != imageRequest || images != imageSources()) return@post
                if (set.lock == null && set.home == null) {
                    if (images.empty && !set.live) obtainWallpaperAccess()
                    else if (!images.empty) Lg.w(TAG, "wallpaper saved image unavailable")
                    return@post
                }
                if (images.empty && !set.sources.empty) {
                    loadedImages = set.sources
                    writeString(AodWallpaperImages.KEY, set.sources.text())
                    store.remember(appliedConfigId, store.current())
                    if (draftConfigId != appliedConfigId) {
                        store.remember(draftConfigId, draftWallpaper().copy(images = set.sources))
                    }
                }
                Lg.i(TAG, "wallpaper loaded lockId=${set.lockId} homeId=${set.homeId} " +
                    "lock=${set.lock?.width}x${set.lock?.height} home=${set.home?.width}x${set.home?.height} " +
                    "lockSig=${wallpaperSig(set.lock)} homeSig=${wallpaperSig(set.home)}")
                preview.setWallpapers(set.lock, set.home, set.sources)
                val photo = stylePhotoUri
                if (!photo.isNullOrBlank()) {
                    if (photo == set.sources.lock) preview.stylePhoto = set.lock
                    else if (photo == set.sources.home) preview.stylePhoto = set.home
                }
            }
        }.apply { name = "aod-wallpaper"; isDaemon = true }.start()
    }

    private class WallpaperSet(
        val lock: Bitmap?,
        val home: Bitmap?,
        val lockId: Int,
        val homeId: Int,
        val sources: AodWallpaperImages,
        val live: Boolean = false,
    )

    private fun readWallpapers(images: AodWallpaperImages): WallpaperSet {
        if (!images.empty) {
            fun read(source: String): Bitmap? {
                if (source.isEmpty()) return null
                return runCatching {
                    context.contentResolver.openInputStream(android.net.Uri.parse(source))?.use {
                        android.graphics.BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            }
            val lock = read(images.lock)
            val home = if (images.lock == images.home) lock else read(images.home)
            return WallpaperSet(lock, home, images.lock.hashCode(), images.home.hashCode(), images)
        }
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
            ?: return WallpaperSet(null, null, -1, -1, images)
        val homeId = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        val lockId = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
        val live = runCatching { wm.wallpaperInfo != null }.getOrDefault(false)
        val home = if (live) null else readWallpaperDrawable(wm, WallpaperManager.FLAG_SYSTEM)
        val lock = if (lockId > 0) readWallpaperDrawable(wm, WallpaperManager.FLAG_LOCK) ?: home else home
        val h = home?.let { AodPhotoChannel.saveWallpaper(context, AodWallpaperImages.INITIAL_HOME, it) }.orEmpty()
        val l = if (lock === home) h else lock?.let {
            AodPhotoChannel.saveWallpaper(context, AodWallpaperImages.INITIAL_LOCK, it)
        }.orEmpty()
        return WallpaperSet(lock, home, lockId, homeId, AodWallpaperImages(l, h), live)
    }

    /** 8×8 降采样均值签名：诊断两张壁纸是不是同一张，不参与渲染。 */
    private fun wallpaperSig(bmp: Bitmap?): String {
        if (bmp == null) return "-"
        val stepX = (bmp.width / 8).coerceAtLeast(1)
        val stepY = (bmp.height / 8).coerceAtLeast(1)
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
                n++
                x += stepX
            }
            y += stepY
        }
        return "%02x%02x%02x".format(r / n, g / n, b / n)
    }

    /** 读指定壁纸并铺成 1080 宽；失败只记日志，由调用方决定补权限或提示。 */
    private fun readWallpaperDrawable(wm: WallpaperManager, which: Int): Bitmap? = try {
        val drawable = wm.getDrawable(which)
        if (drawable == null) {
            null
        } else {
            val sourceW = drawable.intrinsicWidth.takeIf { it > 0 } ?: 1080
            val sourceH = drawable.intrinsicHeight.takeIf { it > 0 } ?: 2400
            val targetW = 1080
            val targetH = (sourceH.toFloat() * targetW / sourceW).toInt().coerceAtLeast(1)
            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { target ->
                val canvas = Canvas(target)
                drawable.setBounds(0, 0, targetW, targetH)
                drawable.draw(canvas)
            }
        }
    } catch (t: Throwable) {
        Lg.w(TAG, "wallpaper load failed flag=$which ${t.javaClass.simpleName}: ${t.message}")
        null
    }

    // 模块图片有变时重读，不再跟随系统壁纸编号刷新。
    private fun refreshWallpapersIfChanged() {
        if (!bound || !wallpaperLoaded || loadedImages == imageSources()) return
        reloadWallpaper()
    }

    /**
     * 系统壁纸读取同时校验旧存储权限与图片权限。
     * 旧存储权限在新系统上无法由界面授予，用 root 补授；图片权限走系统弹窗。
     */
    private fun obtainWallpaperAccess() {
        if (!WallpaperAccessPolicy.shouldRequest(wallpaperAccessRequested)) {
            notifyWallpaperUnreadable()
            return
        }
        wallpaperAccessRequested = true
        Thread {
            val granted = if (
                context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                true
            } else {
                runRoot("pm grant ${context.packageName} ${Manifest.permission.READ_EXTERNAL_STORAGE}")
            }
            Lg.i(TAG, "wallpaper legacy permission granted=$granted")
            if (!granted) {
                notifyWallpaperUnreadable()
                return@Thread
            }
            val needMedia = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) !=
                PackageManager.PERMISSION_GRANTED
            val activity = context as? Activity
            Lg.i(TAG, "wallpaper media need=$needMedia activity=${activity != null}")
            if (needMedia && activity != null) {
                activity.runOnUiThread {
                    activity.requestPermissions(
                        arrayOf(Manifest.permission.READ_MEDIA_IMAGES),
                        REQ_WALLPAPER_MEDIA,
                    )
                }
            } else if (needMedia) {
                notifyWallpaperUnreadable()
            } else {
                reloadWallpaper()
            }
        }.apply { name = "aod-wallpaper-grant"; isDaemon = true }.start()
    }

    /** 图片权限结果：授权后重读，拒绝则提示并保持内置背景。 */
    fun onWallpaperMediaResult(granted: Boolean) {
        Lg.i(TAG, "wallpaper media permission granted=$granted")
        if (granted) reloadWallpaper() else notifyWallpaperUnreadable()
    }

    private fun reloadWallpaper() {
        wallpaperLoaded = false
        loadWallpaper()
    }

    private fun notifyWallpaperUnreadable() {
        if (!WallpaperAccessPolicy.shouldNotify(wallpaperUnreadableNotified)) return
        wallpaperUnreadableNotified = true
        Lg.i(TAG, "wallpaper unreadable notice shown")
        preview.post {
            Toast.makeText(context, R.string.settings_aod_wallpaper_unreadable, Toast.LENGTH_LONG).show()
        }
    }

    /** root 执行单条命令，返回是否成功。 */
    private fun runRoot(command: String): Boolean = try {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        process.inputStream.readBytes()
        process.waitFor() == 0
    } catch (t: Throwable) {
        Lg.w(TAG, "root command failed ${t.javaClass.simpleName}: ${t.message}")
        false
    }

    private fun buildSheet(title: String, desc: String): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(context)
        val scroll = NestedScrollView(context).apply {
            isFillViewport = false
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(dp(22f), dp(22f), dp(22f), dp(22f), 0f, 0f, 0f, 0f)
                setColor(context.getColor(R.color.lg_plate_700))
            }
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_aod_sheet)
            setPadding(0, dpi(8f), 0, dpi(20f))
        }
        scroll.addView(content)
        content.addView(
            View(context).apply { setBackgroundResource(R.drawable.bg_aod_grip) },
            LinearLayout.LayoutParams(dpi(38f), dpi(4f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dpi(2f)
                bottomMargin = dpi(10f)
            },
        )
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dpi(16f), 0, dpi(16f), dpi(10f))
        }
        val titles = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titles.addView(
            TextView(context).apply {
                text = title
                textSize = 17f
                setTextColor(ink100)
                typeface = Typeface.DEFAULT_BOLD
            },
        )
        titles.addView(
            TextView(context).apply {
                text = desc
                textSize = 10.5f
                letterSpacing = 0.02f
                setTextColor(ink400)
                typeface = Typeface.MONOSPACE
                setPadding(0, dpi(6f), 0, 0)
            },
        )
        head.addView(titles)
        val close = TextView(context).apply {
            text = "×"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(ink300)
            setBackgroundResource(R.drawable.bg_aod_close)
            contentDescription = context.getString(R.string.settings_aod_sheet_close)
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }
        head.addView(close, LinearLayout.LayoutParams(dpi(30f), dpi(30f)))
        content.addView(
            head,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        dialog.setContentView(scroll)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.behavior.skipCollapsed = true
        }
        return dialog to content
    }

    private fun missing(id: String) {
        Lg.w(TAG, "bind skipped: missing view $id")
    }

    private fun indexOf(state: SceneState): Int = when (state) {
        SceneState.AOD -> 0
        SceneState.LOCK -> 1
        SceneState.HOME -> 2
    }

    private fun styleOf(id: String): AodStyle = AodStyleCatalog.find(id)

    private fun edgeText(edge: TransitionEdge, t: Float): String =
        stateName(edge.from) + " → " + stateName(edge.to) + " · " + (t * 100f).roundToInt() + "%"

    private fun stateName(state: SceneState): String = context.getString(
        when (state) {
            SceneState.AOD -> R.string.settings_aod_state_aod
            SceneState.LOCK -> R.string.settings_aod_state_lock
            SceneState.HOME -> R.string.settings_aod_state_home
        },
    )

    private fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Float): Float = value * density

    private fun dpi(value: Float): Int = (value * density).toInt()
}
