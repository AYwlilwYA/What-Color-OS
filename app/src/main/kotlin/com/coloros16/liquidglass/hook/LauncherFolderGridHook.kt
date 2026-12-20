package com.coloros16.liquidglass.hook

import android.content.Context
import com.coloros16.liquidglass.engine.LauncherFolderStyle
import com.coloros16.liquidglass.log.Lg
import io.github.libxposed.api.XposedInterface

// 闭合态沿用系统分页、末格叠放和命中测试，单独调整行列和排版。
internal object LauncherFolderGridHook {
    private const val DESKTOP = -100

    fun install(api: XposedInterface, loader: ClassLoader, enabled: () -> Boolean) {
        fun type(name: String) = Class.forName("com.android.launcher3." + name, false, loader)
        val info = type("model.data.FolderInfo")
        val item = type("model.data.ItemInfo")
        val container = item.getField("container")
        val spanX = item.getDeclaredField("spanX").apply { isAccessible = true }
        val spanY = item.getDeclaredField("spanY").apply { isAccessible = true }
        val col = info.getDeclaredMethod("getPreviewColumn")
        val row = info.getDeclaredMethod("getPreviewRow")
        val rule = type("folder.OplusClippedFolderIconLayoutRule")
        val init = rule.getDeclaredMethod("init", Context::class.java, IntArray::class.java,
            IntArray::class.java, java.lang.Float.TYPE, java.lang.Boolean.TYPE)
        val owner = rule.getField("mInfo")
        val size = rule.getField("mBaselineIconSize")
        val scale = rule.getField("mBaselineIconScale")
        val stackedSize = rule.getField("mStackedBaselineSubIconSize")
        val padX = rule.getField("mPreviewPaddingX")
        val padY = rule.getField("mPreviewPaddingY")
        val gapX = rule.getField("mPreviewSubIconGapX")
        val gapY = rule.getField("mPreviewSubIconGapY")
        val mode = XposedInterface.ExceptionMode.PROTECTIVE
        var lastColumns = 0
        var lastRows = 0
        fun custom(data: Any?) = enabled() && data != null && container.getInt(data) == DESKTOP &&
            LauncherFolderStyle.expandedGrid(spanX.getInt(data), spanY.getInt(data))

        // 两轴均安装完毕才向系统提供新网格。
        var ready = false
        for ((getter, span) in listOf(col to spanX, row to spanY)) {
            api.hook(getter).setExceptionMode(mode).intercept { chain ->
                val data = chain.getThisObject()
                if (ready && custom(data)) span.getInt(data) else chain.proceed()
            }
        }
        api.hook(init).setExceptionMode(mode).intercept { chain ->
            val result = chain.proceed()
            val target = chain.getThisObject() ?: return@intercept result
            val data = owner.get(target)
            if (!ready || !custom(data)) return@intercept result
            val area = chain.getArg(1) as? IntArray ?: return@intercept result
            if (area.size < 2) return@intercept result
            val columns = spanX.getInt(data)
            val rows = spanY.getInt(data)
            val old = size.getFloat(target)
            val oldScale = scale.getFloat(target)
            val layout = LauncherFolderStyle.preview(columns, rows, area[0], area[1], old,
                padY.getFloat(target), gapY.getFloat(target), old / oldScale) ?: return@intercept result
            val factor = layout.icon / old
            size.setFloat(target, layout.icon)
            scale.setFloat(target, oldScale * factor)
            stackedSize.setFloat(target, stackedSize.getFloat(target) * factor)
            padX.setFloat(target, layout.padX)
            padY.setFloat(target, layout.padY)
            gapX.setFloat(target, layout.gapX)
            gapY.setFloat(target, layout.gapY)
            if (lastColumns != columns || lastRows != rows) {
                lastColumns = columns
                lastRows = rows
                Lg.i("LiquidGlass", "launcher-folder closed grid=$columns x $rows icon=" + layout.icon.toInt())
            }
            result
        }
        // 让系统的原有容量及位置算法读取同一组行列数。
        fun caller(cls: Class<*>, name: String, vararg params: Class<*>) {
            runCatching { api.deoptimize(cls.getDeclaredMethod(name, *params)) }
        }
        val int = Integer.TYPE
        for (name in listOf("getMaxPreviewChildWithStacked", "getMaxPreviewIconWithStacked",
                "getMaxPreviewIconWithoutStacked", "getAllTypeMaxPreviewIconWithStacked")) caller(info, name)
        caller(type("folder.FolderGridOrganizer"), "calculateGridSize", int)
        caller(type("folder.FolderIcon"), "updatePreviewWithTouch", int, int)
        caller(rule, "initForIconWithExtendedGrids", Context::class.java, int, int)
        caller(rule, "computePreviewItemDrawingParams", int, int, type("folder.PreviewItemDrawingParams"))
        ready = true
    }
}
