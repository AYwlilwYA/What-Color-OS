package com.coloros16.liquidglass.hook

import android.graphics.Canvas
import android.graphics.Point
import android.graphics.Rect
import com.coloros16.liquidglass.config.Prefs
import com.coloros16.liquidglass.engine.LauncherFolderStyle.DragAxis
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal object LauncherFolderResizeHook {
    private const val TAG = "LiquidGlass"
    private const val DESKTOP = -100
    private data class Drag(val x: DragAxis, val y: DragAxis)

    fun install(api: XposedInterface, loader: ClassLoader, enabled: () -> Boolean) {
        fun type(name: String) = Class.forName("com.android." + name, false, loader)
        fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }
        val frame = type("launcher.layout.ItemResizeFrame")
        val host = type("launcher.layout.IVariableSizeHostView")
        val folder = type("launcher3.folder.FlexibleFolderIcon")
        val cell = type("launcher3.CellLayout")
        val info = type("launcher3.model.data.ItemInfo")
        val int = Integer.TYPE
        val setup = frame.getDeclaredMethod("setupForItemView", host, cell, type("launcher3.dragndrop.DragLayer"))
        val maxWidth = frame.field("mMaxHSpan")
        val maxHeight = frame.field("mMaxVSpan")
        val getInfo = folder.getMethod("getHostViewInfo")
        val container = info.getField("container")
        val columns = cell.getMethod("getCountX")
        val rows = cell.getMethod("getCountY")
        fun desktop(view: Any?): Any? {
            if (!enabled() || !folder.isInstance(view)) return null
            return getInfo.invoke(view)?.takeIf { container.getInt(it) == DESKTOP }
        }

        val begin = frame.getDeclaredMethod("beginResizeIfPointInRegion", int, int)
        val item = frame.field("mItemView")
        val layout = frame.field("mCellLayout")
        val manager = frame.field("mResizeAnimManager")
        val fingerX = frame.field("mBaselineXForFinger")
        val fingerY = frame.field("mBaselineYForFinger")
        val size = fingerX.type.getMethod("size")
        val cellRect = cell.getMethod("cellToRect", int, int, int, int, Rect::class.java)
        val cellX = info.field("cellX")
        val cellY = info.field("cellY")
        val spanX = info.field("spanX")
        val spanY = info.field("spanY")
        val coordinates = type("launcher.layout.resizeframeanim.ResizeFrameAnimManager\$FrameCoordinatesInfo")
        val region = try {
            manager.type.getDeclaredMethod("getRegionForTouchPointInfo", host, coordinates, java.lang.Double.TYPE, Rect::class.java)
        } catch (_: NoSuchMethodException) {
            manager.type.getDeclaredMethod("getRegionForTouchPointInfo", coordinates, java.lang.Double.TYPE, Rect::class.java)
        }
        val animTo = manager.type.field("animTo")
        val acceptedX = animTo.type.field("spanX")
        val acceptedY = animTo.type.field("spanY")
        val stateIndex = region.parameterCount - 3
        val dragPoint = coordinates.getMethod("getDragPoint")
        val setTarget = coordinates.getMethod("setToSpan", int, int)
        val drags = WeakHashMap<Any, Drag>()
        val mode = XposedInterface.ExceptionMode.PROTECTIVE
        var preview: WeakReference<Any>? = null
        var lastSize = 0
        // 在原生弹簧预览校验空位前替换四档目标。
        region.isAccessible = true
        api.hook(region).setExceptionMode(mode).intercept { chain ->
            val drag = if (enabled() && (stateIndex == 0 || folder.isInstance(chain.getArg(0)))) drags[chain.getThisObject()] else null
            if (drag != null) {
                val state = chain.getArg(stateIndex)
                val point = dragPoint.invoke(state) as Point
                val accepted = animTo.get(chain.getThisObject())
                setTarget.invoke(state, drag.x.target(point.x, acceptedX.getInt(accepted)),
                    drag.y.target(point.y, acceptedY.getInt(accepted)))
                0
            } else chain.proceed()
        }

        // 每次系统重置手指基准时同步网格间距和当前跨度。
        begin.isAccessible = true
        api.hook(begin).setExceptionMode(mode).intercept { chain ->
            val result = chain.proceed()
            val owner = chain.getThisObject() ?: return@intercept result
            val anim = manager.get(owner) ?: return@intercept result
            drags.remove(anim)
            if (result != true) return@intercept result
            val data = desktop(item.get(owner)) ?: return@intercept result
            val grid = layout.get(owner)
            val origin = Rect()
            val next = Rect()
            cellRect.invoke(grid, 0, 0, 1, 1, origin)
            cellRect.invoke(grid, 1, 1, 1, 1, next)
            val x = DragAxis.start(columns.invoke(grid) as Int, cellX.getInt(data), spanX.getInt(data),
                size.invoke(fingerX.get(owner)) as Int, next.left - origin.left)
            val y = DragAxis.start(rows.invoke(grid) as Int, cellY.getInt(data), spanY.getInt(data),
                size.invoke(fingerY.get(owner)) as Int, next.top - origin.top)
            if (x != null && y != null) drags[anim] = Drag(x, y)
            result
        }

        // 只放宽当前桌面文件夹的调整框，保留系统的最小尺寸和布局提交。
        setup.isAccessible = true
        api.hook(setup).setExceptionMode(mode).intercept { chain ->
            val result = chain.proceed()
            val owner = chain.getThisObject() ?: return@intercept result
            if (!folder.isInstance(chain.getArg(0))) return@intercept result
            preview = null
            LauncherFolderStyleHook.refresh(Prefs.read(api))
            val data = desktop(chain.getArg(0)) ?: return@intercept result
            val grid = chain.getArg(1)
            val w = columns.invoke(grid) as Int
            val h = rows.invoke(grid) as Int
            if (w > 0 && h > 0) {
                maxWidth.setInt(owner, w)
                maxHeight.setInt(owner, h)
                preview = WeakReference(data)
                lastSize = 0
                Lg.i(TAG, "launcher-folder resize grid=$w x $h")
            }
            result
        }

        runCatching {
            val big = type("launcher3.folder.big.BigFolderPreviewItemManager")
            val draw = big.getDeclaredMethod("draw", Canvas::class.java, java.lang.Boolean.TYPE)
            val icon = type("launcher3.folder.PreviewItemManager").field("mIcon")
            val adjusting = folder.getField("mIsResizeFrameShow")
            val converting = folder.getField("mInConvertAnim")
            val background = type("launcher3.folder.FolderIcon").field("mBackground")
            val spacing = background.type.field("mSpacingConfig")

            // 当前调整框使用图标实际宽高建层，绘制完成立刻恢复布局参数。
            api.hook(draw).setExceptionMode(mode).intercept { chain ->
                val current = preview?.get() ?: return@intercept chain.proceed()
                val view = icon.get(chain.getThisObject()) as? android.view.View ?: return@intercept chain.proceed()
                if (!adjusting.getBoolean(view) && !converting.getBoolean(view)) return@intercept chain.proceed()
                val data = getInfo.invoke(view) ?: return@intercept chain.proceed()
                if (current !== data || !enabled()) return@intercept chain.proceed()
                val bg = background.get(view) ?: return@intercept chain.proceed()
                val original = spacing.get(bg) ?: return@intercept chain.proceed()
                val x = spanX.getInt(data)
                val y = spanY.getInt(data)
                if (lastSize != x * 100 + y) {
                    lastSize = x * 100 + y
                    Lg.i(TAG, "launcher-folder preview=$x x $y view=" + view.width + "x" + view.height)
                }
                spacing.set(bg, null)
                try {
                    chain.proceed()
                } finally {
                    spacing.set(bg, original)
                }
            }
        }.onFailure { Lg.w(TAG, "launcher-folder preview unavailable", it) }
    }
}
