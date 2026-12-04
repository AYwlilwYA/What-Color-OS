package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import com.coloros16.liquidglass.engine.edit.ClockFonts
import com.coloros16.liquidglass.engine.edit.ClockStyle
import com.coloros16.liquidglass.hook.DeviceClockFont

/**
 * 时钟字型唯一解析件：默认档取设备息屏应用自带的时钟字型，用户改过字体或字重才走系统族。
 *
 * 两组画布与预览共用，避免同一配置在不同入口画出不同笔画。
 */
object ClockTypefaces {

    private var thin: Typeface? = null
    private var date: Typeface? = null

    /** 时间字型；sans 族一律走设备时钟字型，其它族走系统。 */
    fun timeOf(context: Context, style: ClockStyle): Typeface {
        val family = ClockFonts.normalize(style.fontFamily)
        if (family == ClockFonts.SANS) {
            if (style.weight == ClockStyle.DEFAULT_WEIGHT) return thin(context)
            val weight = style.weight.coerceIn(ClockStyle.MIN_WEIGHT, ClockStyle.MAX_WEIGHT)
            return DeviceClockFont.obtain(context.cacheDir, weight) ?: systemWeight(weight)
        }
        val base = when (family) {
            ClockFonts.SERIF -> Typeface.SERIF
            ClockFonts.MONO -> Typeface.MONOSPACE
            ClockFonts.CASUAL -> Typeface.create("casual", Typeface.NORMAL)
            else -> Typeface.SANS_SERIF
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return base
        return runCatching { Typeface.create(base, style.weight, false) }.getOrDefault(base)
    }

    /** 设备字型不可用时的系统字重退路。 */
    private fun systemWeight(weight: Int): Typeface {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return Typeface.SANS_SERIF
        return runCatching { Typeface.create(Typeface.SANS_SERIF, weight, false) }
            .getOrDefault(Typeface.SANS_SERIF)
    }

    /** 日期与附加信息字型。 */
    fun date(): Typeface = date
        ?: Typeface.create("sans-serif-medium", Typeface.NORMAL).also { date = it }

    /** 设备时钟细体：先取息屏应用自带字型，取不到退系统 sans-serif-thin。 */
    fun deviceThin(context: Context): Typeface = thin
        ?: (
            DeviceClockFont.obtain(context.cacheDir)
                ?: Typeface.create("sans-serif-thin", Typeface.NORMAL)
            ).also { thin = it }

    private fun thin(context: Context): Typeface = deviceThin(context)
}