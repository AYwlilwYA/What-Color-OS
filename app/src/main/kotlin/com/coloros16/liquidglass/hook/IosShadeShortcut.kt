package com.coloros16.liquidglass.hook

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.coloros16.liquidglass.engine.KeyguardShortcutMotion
import com.coloros16.liquidglass.engine.edit.PillType
import com.coloros16.liquidglass.hook.aod.ExtraPillActions
import com.coloros16.liquidglass.log.Lg

internal class IosShadeShortcut(
    context: Context,
    val type: PillType,
    private val wallpaper: () -> Bitmap? = { null },
) : View(context) {
    private val lens = ShortcutSurface.Lens()
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val torch = type == PillType.FLASHLIGHT
    private var artwork: NativeShortcutArtwork? = null
    private var callback: CameraManager.TorchCallback? = null
    private var camera: CameraManager? = null
    private var cameraId: String? = null
    private var ready = false
    private var pressStart = 0L
    private var from = 0f
    private var down = false

    init {
        reload()
        isFocusable = true
        setOnClickListener {
            val locked = runCatching { context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked }.getOrNull()
            if (!IosShadeShortcutPolicy.canLaunch(isEnabled, isShown && alpha > 0f, locked)) return@setOnClickListener
            val id = cameraId
            if (!torch || callback == null) {
                ExtraPillActions.perform(context, type.id)
            } else if (id != null && ready) {
                runCatching { camera?.setTorchMode(id, !isActivated) }
                    .onFailure { Lg.w(IosNotificationCenterHook.TAG, "shortcut torch ${it.javaClass.simpleName}") }
            }
        }
    }

    private fun reload() {
        artwork = NativeShortcutArtwork.load(context, torch)
        visibility = if (artwork == null) GONE else VISIBLE
        contentDescription = artwork?.label
        layoutArt()
        invalidate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reload()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!torch || callback != null || artwork == null) return
        runCatching {
            val manager = context.getSystemService(CameraManager::class.java) ?: return
            val id = manager.cameraIdList.firstOrNull {
                val info = manager.getCameraCharacteristics(it)
                info.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                    info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            val listener = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId != id || callback !== this) return
                    ready = true
                    isActivated = enabled
                    invalidate()
                }

                override fun onTorchModeUnavailable(cameraId: String) {
                    if (cameraId != id || callback !== this) return
                    ready = false
                    isActivated = false
                    invalidate()
                }
            }
            manager.registerTorchCallback(listener, handler)
            callback = listener
            camera = manager
            cameraId = id
        }.onFailure { Lg.w(IosNotificationCenterHook.TAG, "shortcut listener ${it.javaClass.simpleName}") }
    }

    override fun onDetachedFromWindow() {
        val listener = callback
        callback = null
        if (listener != null) runCatching { camera?.unregisterTorchCallback(listener) }
        camera = null
        cameraId = null
        ready = false
        isActivated = false
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = android.widget.Button::class.java.name
        if (torch && ready) {
            info.isCheckable = true
            info.isChecked = isActivated
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutArt()
    }

    private fun layoutArt() {
        val art = artwork ?: return
        art.layout(minOf(width, height, art.nativeDiameter))
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (down == isPressed) return
        val now = SystemClock.uptimeMillis()
        from = KeyguardShortcutMotion.pressure(from, down, now - pressStart)
        pressStart = now
        down = isPressed
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val art = artwork ?: return
        val size = art.diameter
        if (size <= 0) return
        val elapsed = SystemClock.uptimeMillis() - pressStart
        val pressure = KeyguardShortcutMotion.pressure(from, down, elapsed)
        if (elapsed < (if (down) KeyguardShortcutMotion.PRESS_MS else KeyguardShortcutMotion.RELEASE_MS)) {
            postInvalidateOnAnimation()
        }
        val dx = (width - size) / 2
        val dy = (height - size) / 2
        val radius = size * .5f
        val scale = 1f - .035f * pressure
        val save = canvas.save()
        try {
            canvas.translate(dx.toFloat(), dy.toFloat())
            canvas.scale(scale, scale, radius, radius)
            val host = parent as? View
            val glass = host != null && lens.draw(canvas, wallpaper(), left + dx, top + dy,
                size, host.width, host.height, 1f)
            if (!glass) art.circle.draw(canvas)
            ShortcutSurface.draw(canvas, highlight, radius, radius, radius, false, pressure, glass = true)
            art.stroke?.draw(canvas)
            (if (isActivated) art.active ?: art.icon else art.icon).draw(canvas)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}

// 独立加载系统锁屏素材，保留每层的原始留白。
internal class NativeShortcutArtwork private constructor(
    val circle: Drawable,
    val stroke: Drawable?,
    val icon: Drawable,
    val active: Drawable?,
    val label: String,
) {
    val nativeDiameter = circle.intrinsicWidth
    var diameter = 0
        private set

    fun layout(size: Int) {
        diameter = size
        circle.setBounds(0, 0, size, size)
        stroke?.setBounds(0, 0, size, size)
        fun center(drawable: Drawable) {
            val edge = IosShadeShortcutPolicy.edge(size, nativeDiameter, drawable.intrinsicWidth)
            val start = (size - edge) / 2
            drawable.setBounds(start, start, start + edge, start + edge)
        }
        center(icon)
        active?.let { center(it) }
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"

        fun load(context: Context, torch: Boolean): NativeShortcutArtwork? {
            val res = context.resources
            val name = if (torch) "affordance_flashlight_icon" else "affordance_camera_icon"
            fun drawable(key: String): Drawable? = runCatching {
                val id = res.getIdentifier(key, "drawable", SYSTEM_UI)
                if (id == 0) null else res.getDrawable(id, context.theme).mutate()
                    .takeIf { it.intrinsicWidth > 0 && it.intrinsicHeight > 0 }
            }.getOrNull()
            val circle = drawable("affordance_background_circle")
            val icon = drawable(name)
            if (circle == null || icon == null) {
                Lg.w(IosNotificationCenterHook.TAG, "shortcut missing icon=$name circle=${circle != null}")
                return null
            }
            val stroke = drawable("affordance_background_circle_stroke")
            val active = if (torch) drawable("affordance_flashlight_on_icon") else null
            val labelName = if (torch) "quick_settings_flashlight_label" else "accessibility_camera_button"
            val label = runCatching { res.getString(res.getIdentifier(labelName, "string", SYSTEM_UI)) }
                .getOrElse { if (torch) "手电筒" else "相机" }
            Lg.i(IosNotificationCenterHook.TAG, "shortcut native=$name circle=${circle.intrinsicWidth} icon=${icon.intrinsicWidth} active=${active?.intrinsicWidth}")
            return NativeShortcutArtwork(circle, stroke, icon, active, label)
        }
    }
}
