package com.coloros16.liquidglass.engine

import com.coloros16.liquidglass.engine.edit.ClockLayout
import com.coloros16.liquidglass.engine.edit.EditAnchorOverlay
import com.coloros16.liquidglass.engine.edit.EditSurface
import com.coloros16.liquidglass.engine.edit.LockLayoutSettings

/**
 * 样式时钟锚点 + 用户编辑配置 → 状态机锚点。
 *
 * 位置逐轴替换：该轴仍是缺省值就落在样式锚点，编辑过就取用户值；
 * 缩放与两轴拉伸相乘：样式给基线大小，用户再按比例调。
 * 没有样式锚点时基线取缺省位与原样大小，等价于纯编辑配置。
 */
object ClockAnchorCompose {

    /**
     * 无样式契约时的锁屏基线：这类款在锁屏静止时交回系统原生钟，基线取原生钟位置。
     *
     * 原生锁屏钟水平居中、钟心约 0.198 屏高，缩放对齐原生字高。
     * 「未编辑」哨兵仍由 [EditAnchorOverlay.defaultYOf] 给，基线值单独取系统锁屏锚点。
     */
    private val LOCK_BASE = ClockAnchor(centerX = 0.49f, centerY = 0.198f, scale = 0.79f)

    /** 无样式锚点时的基线：锁屏取系统固有锚点，息屏取编辑缺省位。 */
    fun baseOf(surface: EditSurface): ClockAnchor = when (surface) {
        EditSurface.LOCK -> LOCK_BASE
        EditSurface.AOD -> ClockAnchor(
            centerX = EditAnchorOverlay.defaultX(),
            centerY = EditAnchorOverlay.defaultYOf(surface),
        )
    }

    /** 合成锚点；[base] 为 null 表示该样式没有世界契约。 */
    fun compose(base: ClockAnchor?, settings: LockLayoutSettings): ClockAnchor {
        val b = base ?: baseOf(settings.surface)
        return ClockAnchor(
            centerX = ClockLayout.configToVisual(
                settings.clockX, b.centerX, EditAnchorOverlay.defaultX(),
            ),
            centerY = ClockLayout.configToVisual(
                settings.clockY, b.centerY, EditAnchorOverlay.defaultYOf(settings.surface),
            ),
            scale = b.scale * settings.clockScale,
            alpha = b.alpha,
            rotationDeg = b.rotationDeg,
            stretchX = b.stretchX * settings.clockStretchX,
            stretchY = b.stretchY * settings.clockStretchY,
            tiltX = settings.clockTiltX,
            tiltY = settings.clockTiltY,
            perspective = settings.clockPerspective,
        )
    }
}
