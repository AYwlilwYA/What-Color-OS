package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import com.coloros16.liquidglass.engine.HandPaintLayout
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

    /** 日期与附加信息字型：官方 `AodTextView` 取系统 SysSans 的 400 档。 */
    fun date(): Typeface = date
        ?: (deviceText() ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)).also { date = it }

    /**
     * 手绘款息屏时钟字型：官方 `TimeView` 水平档取 ClockPGX，字重取布局 `textWidget`。
     *
     * 该字型是可变字型（wght 100..1000，默认 550），必须按 330 出实例，
     * 直接用默认实例会明显偏粗偏宽。
     */
    fun handPaint(context: Context): Typeface {
        handPaintFace?.let { return it }
        val face = DeviceClockFont.obtain(context.cacheDir, CLOCK_ASSET, HandPaintLayout.CLOCK_WEIGHT)
            ?: Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        handPaintFace = face
        return face
    }

    @Volatile private var handPaintFace: Typeface? = null

    /** 官方时间字型 asset（水平档比例字）。 */
    private const val CLOCK_ASSET = "assets/OPlusSans2.0_ClockPGX.ttf"

    /** 官方正文/日期字型（系统字库）。 */
    private const val SYSTEM_TEXT_FONT = "/system/fonts/SysSans-En-Regular.ttf"

    /** 系统正文字型的 400 档；不可用时返回 null 交调用方退系统族。 */
    private fun deviceText(): Typeface? {
        val file = java.io.File(SYSTEM_TEXT_FONT)
        if (!file.isFile) return null
        return runCatching {
            Typeface.Builder(file)
                .setFontVariationSettings("'wght' ${HandPaintLayout.DATE_WEIGHT}")
                .build()
        }.getOrNull()
    }

    /** 设备时钟细体：先取息屏应用自带字型，取不到退系统 sans-serif-thin。 */
    fun deviceThin(context: Context): Typeface = thin
        ?: (
            DeviceClockFont.obtain(context.cacheDir)
                ?: Typeface.create("sans-serif-thin", Typeface.NORMAL)
            ).also { thin = it }

    private fun thin(context: Context): Typeface = deviceThin(context)
}