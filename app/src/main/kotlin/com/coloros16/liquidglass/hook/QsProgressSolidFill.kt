package com.coloros16.liquidglass.hook

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import io.github.libxposed.api.XposedInterface

/**
 * 17.99.02.1020 的 QS 混色激活层会通过 ROM 自己的 drawable 合成。
 * 白填充开启时只接管该激活层，按该 ROM 原来的 bounds 和 clip 绘制，
 * 不改系统 drawable/paint，不触碰底轨、图标、硬件音量面板或其他 ROM。
 */
internal object QsProgressSolidFill {
    private const val HOST = "com.oplus.systemui.qs.base.seek.OplusQsVerticalSeekBar"
    private const val GEOMETRY = "com.coui.appcompat.seekbar.COUIVerticalSeekBar"
    private const val SYSTEM_UI = "com.android.systemui"
    private const val AFFECTED_ROM = "17.99.02.1020"

    // Native view and ancestors already composite their alpha. A separate panel fraction can be
    // stale in the idle display list, because this path need not register the old shader drawable.
    internal const val WHITE_FILL = 0x66FFFFFF

    internal fun <T> withProgressColor(read: () -> Int, write: (Int) -> Unit, draw: () -> T): T {
        val original = read()
        write(WHITE_FILL)
        return try {
            draw()
        } finally {
            write(original)
        }
    }

    private val white = object : ThreadLocal<Paint>() {
        override fun initialValue() = Paint(Paint.ANTI_ALIAS_FLAG)
    }

    fun accepts(versionName: String?) = versionName == AFFECTED_ROM

    fun mount(api: XposedInterface, loader: ClassLoader, enabled: () -> Boolean) {
        // 新 hook 是可选的；其他 ROM 或不兼容的字段布局照旧走既有 factory tint。
        try {
            val host = Class.forName(HOST, false, loader)
            val base = Class.forName(GEOMETRY, false, loader)
            var knownAffected: Boolean? = null
            fun affected(view: View): Boolean = knownAffected ?: try {
                @Suppress("DEPRECATION")
                accepts(view.context.packageManager.getPackageInfo(SYSTEM_UI, 0).versionName)
                    .also { knownAffected = it }
            } catch (_: Exception) {
                false
            }

            mountBaseTrack(api, base, host, enabled, ::affected)
            val method = host.getDeclaredMethod("drawActiveMixColorTrack", Canvas::class.java)
                .apply { isAccessible = true }
            val clipProgress = base.getDeclaredField("mClipProgressRect").apply { isAccessible = true }
            val progress = base.getDeclaredField("mProgressRect").apply { isAccessible = true }
            val background = base.getDeclaredField("mBackgroundRect").apply { isAccessible = true }
            val radiusField = base.getDeclaredField("mCurProgressRadius").apply { isAccessible = true }
            if (clipProgress.type != Rect::class.java || progress.type != Rect::class.java ||
                background.type != Rect::class.java || radiusField.type != Float::class.javaPrimitiveType
            ) return
            api.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (!enabled()) return@intercept chain.proceed()
                    val view = chain.getThisObject() as? View ?: return@intercept chain.proceed()
                    val canvas = chain.getArg(0) as? Canvas ?: return@intercept chain.proceed()
                    if (!affected(view)) return@intercept chain.proceed()
                    val rendered = try {
                        val track = clipProgress.get(view) as Rect
                        val p = progress.get(view) as Rect
                        val bg = background.get(view) as Rect
                        val radius = radiusField.getFloat(view)
                        if (track.isEmpty || bg.isEmpty || !radius.isFinite() || radius < 0f) {
                            false
                        } else {
                            if (bg.left < p.right && p.top < bg.bottom) {
                                val save = canvas.save()
                                try {
                                    if (canvas.clipRect(bg.left, p.top, p.right, bg.bottom)) {
                                        val paint = checkNotNull(white.get())
                                        paint.color = WHITE_FILL
                                        canvas.drawRoundRect(
                                            track.left.toFloat(), track.top.toFloat(),
                                            track.right.toFloat(), track.bottom.toFloat(),
                                            radius, radius, paint,
                                        )
                                    }
                                } finally {
                                    canvas.restoreToCount(save)
                                }
                            }
                            true
                        }
                    } catch (_: Exception) {
                        false
                    }
                    if (rendered) null else chain.proceed()
                }
        } catch (_: Exception) {
            // Existing rendering remains available when this ROM contract isn't present.
        } catch (_: LinkageError) {
            // Host classes/dependencies may vary across ROM generations.
        }
    }
    /**
     * The non-mix branch calls the base class active draw and then paints only an edge/shadow
     * in its fluid-glass proxy. Let the base class keep its exact paths, thumb and clipping.
     */
    private fun mountBaseTrack(
        api: XposedInterface,
        base: Class<*>,
        host: Class<*>,
        enabled: () -> Boolean,
        affected: (View) -> Boolean,
    ) {
        try {
            val method = base.getDeclaredMethod("drawActiveTrack", Canvas::class.java)
                .apply { isAccessible = true }
            val color = base.getDeclaredField("mProgressColor").apply { isAccessible = true }
            val paintField = base.getDeclaredField("mProgressPaint").apply { isAccessible = true }
            if (color.type != Int::class.javaPrimitiveType || paintField.type != Paint::class.java) return

            api.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val view = chain.getThisObject() as? View ?: return@intercept chain.proceed()
                    if (!host.isInstance(view) || !enabled() || !affected(view)) {
                        return@intercept chain.proceed()
                    }
                    val paint = paintField.get(view) as? Paint ?: return@intercept chain.proceed()
                    val originalPaintColor = paint.color
                    try {
                        withProgressColor(
                            { color.getInt(view) },
                            { color.setInt(view, it) },
                            { chain.proceed() },
                        )
                    } finally {
                        paint.color = originalPaintColor
                    }
                }
        } catch (_: Exception) {
            // Stock drawing is still available when the fallback track layout differs.
        } catch (_: LinkageError) {
            // Do not affect the independent mix-color path if the base hook cannot mount.
        }
    }

}
