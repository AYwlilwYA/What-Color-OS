package com.coloros16.liquidglass.hook.aod.v2

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.coloros16.liquidglass.hook.aod.AodTransitionLayer
import com.coloros16.liquidglass.log.Lg

/**
 * 常驻独立过渡幕布：一次建窗，之后只切 visibility，不在过渡中拆装窗口。
 *
 * 窗口类型与旧链路已验证参数一致（2017），标题不同便于 `dumpsys SurfaceFlinger --list` 区分。
 */
class PersistentCurtainHost(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private var root: FrameLayout? = null

    /** 幕布绘制层；窗口被系统摘掉后重建。 */
    var layer: AodTransitionLayer? = null
        private set

    val isShowing: Boolean get() = root?.visibility == View.VISIBLE

    /** 建窗一次并常驻；失败返回 false，由调用方回落旧链路。 */
    fun ensure(): Boolean {
        root?.let { return true }
        val manager = wm ?: run {
            Lg.e(TAG, "v2-curtain 无 WindowManager")
            return false
        }
        val host = FrameLayout(ctx)
        host.tag = TAG
        val view = AodTransitionLayer(ctx)
        host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        host.visibility = View.GONE
        host.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                Lg.i(TAG, "v2-curtain attach hid=${System.identityHashCode(v)}")
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (root !== v) return
                root = null
                layer = null
                Lg.i(TAG, "v2-curtain detached hid=${System.identityHashCode(v)}")
            }
        })
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            OVERLAY_WINDOW_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = WINDOW_TITLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setFitInsetsTypes(0)
                setFitInsetsSides(0)
            }
        }
        return try {
            manager.addView(host, lp)
            root = host
            layer = view
            Lg.i(TAG, "v2-curtain create hid=${System.identityHashCode(host)}")
            true
        } catch (t: Throwable) {
            Lg.e(TAG, "v2-curtain create 失败 ${t.javaClass.simpleName}: ${t.message}", t)
            false
        }
    }

    fun show(): Boolean {
        if (!ensure()) return false
        root?.visibility = View.VISIBLE
        return true
    }

    /** 隐窗并清空层内状态；窗口保留，下次只切回 VISIBLE。 */
    fun hide() {
        root?.visibility = View.GONE
        layer?.release()
    }

    fun destroy() {
        val host = root ?: return
        hide()
        root = null
        layer = null
        runCatching { wm?.removeView(host) }
    }

    companion object {
        private const val TAG = "LgStageV2"
        private const val WINDOW_TITLE = "LiquidGlassAodStageV2"
        private const val OVERLAY_WINDOW_TYPE = 2017
    }
}
