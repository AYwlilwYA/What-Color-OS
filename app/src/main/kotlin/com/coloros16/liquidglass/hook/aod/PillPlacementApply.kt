package com.coloros16.liquidglass.hook.aod

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.graphics.RectF
import android.graphics.drawable.LayerDrawable
import android.widget.ImageView
import com.coloros16.liquidglass.engine.KeyguardShortcutMotion
import com.coloros16.liquidglass.engine.edit.ExtraPillMath
import java.util.WeakHashMap
import com.coloros16.liquidglass.engine.AodStageAnchors
import com.coloros16.liquidglass.engine.edit.EditLayoutSolver
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings
import com.coloros16.liquidglass.engine.edit.PillPlacement
import com.coloros16.liquidglass.log.Lg
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 大丸位置落地：把编辑配置里的归一化中心与缩放写到系统底部按钮上。
 *
 * 只写 translation 与 scale，不改布局参数（避免触发系统重新测量）；
 * 写入前记原值，撤效果时回原值。
 */
object PillPlacementApply {

    private const val TAG = "LgPillApply"
    private const val THROTTLE_MS = 2000L
    private const val EPS = 0.0005f
    private const val LONG_THROTTLE_MS = 30_000L
    private const val PX_EPS = 0.25f

    private const val ID_BOTTOM_AREA = AodStageAnchors.ID_BOTTOM_AREA
    private const val ID_START_BUTTON = AodStageAnchors.ID_START_BUTTON
    private const val ID_END_BUTTON = AodStageAnchors.ID_END_BUTTON
    private const val PKG_SYSTEMUI = AodStageAnchors.PKG_SYSTEMUI

    private val throttleAt = ConcurrentHashMap<String, Long>()
    private val ids = ConcurrentHashMap<String, Int>()

    private class Origin(
        val tx: Float,
        val ty: Float,
        val sx: Float,
        val sy: Float,
        val pivotX: Float,
        val pivotY: Float,
        val pivotExplicit: Boolean,
        val start: Boolean,
    )

    private val origins = WeakHashMap<View, Origin>()
    private val last = WeakHashMap<View, FloatArray>()
    private val plugins = WeakHashMap<View, Boolean>()
    private val bounds = RectF()
    private val location = IntArray(2)
    private val detached = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            plugins.remove(v)
            restore(v, "detach")
            v.removeOnAttachStateChangeListener(this)
        }
    }

    // 记录插件实际挂在底部区域的匿名按钮。
    internal fun notePluginButton(view: ImageView) {
        if (view.javaClass.name != "com.oplus.keyguard.ui.base.widget.OplusLaunchableImageView") return
        var parent = view.parent as? View
        while (parent != null) {
            if (parent.javaClass.name == "com.oplus.keyguard.ui.base.view.BottomAffordanceContainer") {
                if (plugins.put(view, true) == null) view.addOnAttachStateChangeListener(detached)
                return
            }
            parent = parent.parent as? View
        }
    }

    // 初次落位前记住所属侧，重排后不按新位置交换系统动作。
    private fun buttons(root: View): Pair<View?, View?> {
        var left: View? = null
        var right: View? = null
        for (view in plugins.keys) {
            if (!view.isAttachedToWindow || view.rootView !== root || !view.isShown || view.width == 0) continue
            val start = origins[view]?.start ?: run {
                view.getLocationInWindow(location)
                location[0] + view.width * .5f < root.width * .5f
            }
            if (start) left = view else right = view
        }
        if (left != null || right != null) return left to right
        val area = find(root, ID_BOTTOM_AREA) as? ViewGroup ?: root
        val start = find(area, ID_START_BUTTON)
        val end = find(area, ID_END_BUTTON)
        return if (area.layoutDirection == View.LAYOUT_DIRECTION_RTL) end to start else start to end
    }
    private val rect = EditLayoutSolver.Rect()

    private fun logThrottled(key: String, msg: String, intervalMs: Long = THROTTLE_MS) {
        val now = SystemClock.uptimeMillis()
        val prev = throttleAt[key]
        if (prev != null && now - prev < intervalMs) return
        throttleAt[key] = now
        if (throttleAt.size > 64) throttleAt.clear()
        Lg.i(TAG, "$key: $msg")
    }

    /**
     * 按配置摆放两侧大丸。
     *
     * 左侧槽位配 start_button、右侧按 x 大小判定；配置里没有的槽位一律还原。
     */
    fun apply(root: View?, settings: LockLayoutSettings) {
        if (root == null) {
            logThrottled("pill-noroot", "根视图为空")
            return
        }
        val (start, end) = buttons(root)
        for (previous in origins.keys.toList()) {
            if (previous !== start && previous !== end && previous.rootView === root) restore(previous, "rebind")
        }
        if (start == null && end == null) {
            logThrottled("pill-nobutton", "两侧按钮都未找到")
            return
        }
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        if (w <= 0f || h <= 0f) {
            logThrottled("pill-nosize", "屏幕尺寸未就绪 ${w}x$h")
            return
        }
        val pills = EditLayoutSolver.enabledPills(settings)
        val (left, right) = ExtraPillMath.systemSlots(pills)
        reportOverflow(pills, left, right)
        place(start, left, w, h, "start")
        place(end, right, w, h, "end")
    }

    /**
     * 系统底部只有 start/end 两个宿主，超出的槽位不落地：必须留痕，
     * 否则「用户只配了 2 个」与「配了 8 个只生效 2 个」在日志里同形。
     */
    private fun reportOverflow(
        pills: List<PillPlacement>,
        left: PillPlacement?,
        right: PillPlacement?,
    ) {
        if (pills.size <= 2) return
        val dropped = pills.filter { it !== left && it !== right }
        if (dropped.isEmpty()) return
        logThrottled(
            "pill-overflow",
            "配置 ${pills.size} 个，宿主仅 start/end 两槽，未落地 ${dropped.size} 个：" +
                dropped.joinToString(",") { it.typeId },
            LONG_THROTTLE_MS,
        )
    }

    private fun place(
        view: View?,
        pill: PillPlacement?,
        screenW: Float,
        screenH: Float,
        slot: String,
    ) {
        if (view == null) return
        if (pill == null || !EditLayoutSolver.pillRect(pill, screenW, screenH, rect)) {
            restore(view, slot)
            return
        }
        val vw = view.width
        val vh = view.height
        if (vw <= 0 || vh <= 0) {
            logThrottled("pill-unlaid-$slot", "按钮未布局 ${vw}x$vh")
            return
        }
        val parent = view.parent as? View ?: return
        parent.getLocationInWindow(location)
        var centerX = vw * .5f
        var centerY = vh * .5f
        val host = minOf(vw, vh).toFloat()
        var circle = host
        if (view is ImageView) {
            val layers = view.drawable as? LayerDrawable
            if (layers != null && layers.numberOfLayers >= 3) {
                val native = layers.getDrawable(0).bounds
                if (!native.isEmpty) {
                    bounds.set(native)
                    view.imageMatrix.mapRect(bounds)
                    bounds.offset(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
                    if (bounds.centerX() in 0f..vw.toFloat() && bounds.centerY() in 0f..vh.toFloat()) {
                        centerX = bounds.centerX()
                        centerY = bounds.centerY()
                        circle = minOf(bounds.width(), bounds.height())
                    }
                }
            }
        }
        val dx = rect.centerX - location[0] - (view.left + centerX)
        val dy = rect.centerY - location[1] - (view.top + centerY)
        val scale = KeyguardShortcutMotion.scale(rect.width, circle, host, view.resources.displayMetrics.density)
        val key = view
        val next = floatArrayOf(dx, dy, scale, centerX, centerY)
        val prev = last[key]
        if (prev != null &&
            kotlin.math.abs(prev[0] - dx) < PX_EPS &&
            kotlin.math.abs(prev[1] - dy) < PX_EPS &&
            kotlin.math.abs(prev[2] - scale) < EPS &&
            kotlin.math.abs(prev[3] - centerX) < PX_EPS &&
            kotlin.math.abs(prev[4] - centerY) < PX_EPS
        ) return
        if (!origins.containsKey(key)) {
            origins[key] = Origin(
                view.translationX, view.translationY, view.scaleX, view.scaleY,
                view.pivotX, view.pivotY, view.isPivotSet, slot == "start",
            )
            if (!plugins.containsKey(view)) view.addOnAttachStateChangeListener(detached)
        }
        view.pivotX = centerX
        view.pivotY = centerY
        view.translationX = dx
        view.translationY = dy
        view.scaleX = scale
        view.scaleY = scale
        last[key] = next
        logThrottled(
            "pill-set-$slot",
            String.format(Locale.US, "d=(%.1f,%.1f) s=%.3f type=%s", dx, dy, scale, pill.typeId),
        )
    }

    /** 本件是否写过属性（供调用方判断要不要撤）。 */
    fun tracked(): Boolean = origins.isNotEmpty()

    /** 撤效果：两侧都还原成写入前的原值。 */
    fun restoreAll(root: View?) {
        if (root == null) return
        for (view in origins.keys.toList()) {
            if (view.rootView === root || !view.isAttachedToWindow) restore(view, "release")
        }
    }

    private fun restore(view: View?, slot: String) {
        if (view == null) return
        val origin = origins.remove(view) ?: return
        val applied = last.remove(view) ?: return
        if (!plugins.containsKey(view)) view.removeOnAttachStateChangeListener(detached)
        if (KeyguardShortcutMotion.owns(view.translationX, applied[0])) view.translationX = origin.tx
        if (KeyguardShortcutMotion.owns(view.translationY, applied[1])) view.translationY = origin.ty
        if (KeyguardShortcutMotion.owns(view.scaleX, applied[2])) view.scaleX = origin.sx
        if (KeyguardShortcutMotion.owns(view.scaleY, applied[2])) view.scaleY = origin.sy
        if (KeyguardShortcutMotion.owns(view.pivotX, applied[3]) && KeyguardShortcutMotion.owns(view.pivotY, applied[4])) {
            if (origin.pivotExplicit) {
                view.pivotX = origin.pivotX
                view.pivotY = origin.pivotY
            } else view.resetPivot()
        }
        logThrottled("pill-restore-$slot", "已释放布局")
    }

    fun forget(root: View?) = restoreAll(root)

    private fun find(root: View, name: String): View? {
        val id = id(root, name)
        if (id == 0) return null
        return root.findViewById(id)
    }

    private fun id(view: View, name: String): Int {
        ids[name]?.let { return it }
        val value = runCatching {
            view.resources.getIdentifier(name, "id", PKG_SYSTEMUI)
        }.getOrDefault(0)
        if (value != 0) {
            ids[name] = value
        } else {
            logThrottled("pill-id-miss-$name", "id.$name 解析不到")
        }
        return value
    }
}