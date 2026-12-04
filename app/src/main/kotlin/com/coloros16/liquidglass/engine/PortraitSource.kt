package com.coloros16.liquidglass.engine

/**
 * 人像绘影：布局、画布烘焙与锁屏↔桌面过渡真值。
 *
 * 官方把「画布」当全屏图消费，时钟组左上对齐；锁屏与桌面是两张派生壁纸，
 * 解锁时按 425ms 做缩放 + 双 alpha 互补混合。这里只放纯数值与求值，不碰 Android。
 */
object PortraitSource {

    /** 时钟组左边距（dp）：布局 `clock_layout` 的 paddingLeft。 */
    const val CLOCK_PADDING_LEFT_DP = 20f

    /** 时钟组上边距（dp）：布局 `clock_layout` 的 marginTop。 */
    const val CLOCK_MARGIN_TOP_DP = 93f

    /** 星期字号（dp）：布局 DateView dateType=week。 */
    const val WEEK_TEXT_SIZE_DP = 48f

    /** 时间字号（dp）：布局 TimeView。 */
    const val TIME_TEXT_SIZE_DP = 54f

    /** 时间主字重。 */
    const val TIME_TEXT_WEIGHT = 600

    /** 时间下方字重（underTextWidget）。 */
    const val TIME_UNDER_TEXT_WEIGHT = 330

    /** 「1」点是否走红色（hourRedOne）。 */
    const val HOUR_ONE_RED = true

    /** 时间下方二级组上边距（dp）。 */
    const val SECOND_GROUP_MARGIN_TOP_DP = 4f

    /** 月日字号（dp）。 */
    const val MONTH_DAY_TEXT_SIZE_DP = 16f

    /** 农历字号（dp）。 */
    const val LUNAR_TEXT_SIZE_DP = 16f

    /** 媒体信息最大宽度（dp）。 */
    const val MEDIA_MAX_WIDTH_DP = 200f

    /** 电池行上边距（dp）。 */
    const val BATTERY_MARGIN_TOP_DP = 40f

    /** 通知行上边距（dp）。 */
    const val NOTIFICATION_MARGIN_TOP_DP = 10f

    /** 画布兜底宽度（无底图时）。 */
    const val CANVAS_WIDTH = 1080

    /** 画布兜底高度（无底图时）。 */
    const val CANVAS_HEIGHT = 2376

    /** 烘焙预览图时时钟组左边距（dp）。 */
    const val BAKE_CLOCK_LEFT_DP = 20f

    /** 烘焙预览图时时钟组上边距（dp）；与实时布局的 93 不同，勿混用。 */
    const val BAKE_CLOCK_TOP_DP = 100f

    /** 锁屏↔桌面过渡时长（毫秒）。 */
    const val TRANSITION_MS = 425L

    /** 锁屏静止态的缩放。 */
    const val LOCK_SCALE = 1.1f

    /** 桌面落位态的缩放。 */
    const val REST_SCALE = 1.0f

    /** 过渡曲线：cubic-bezier(0.4, 0, 0.3, 1)。 */
    val TRANSITION_EASING: Easing = CubicBezierEasing(0.4f, 0f, 0.3f, 1f)

    /** 横屏贴图可见窗口起点（v 坐标）：只显示贴图纵向中间 1/3。 */
    const val LANDSCAPE_VISIBLE_FROM = 1f / 3f

    /** 横屏贴图可见窗口终点（v 坐标）。 */
    const val LANDSCAPE_VISIBLE_TO = 2f / 3f

    /** 过渡帧：锁屏层与桌面层的缩放与透明度。 */
    data class Frame(
        val scale: Float,
        val lockAlpha: Float,
        val deskAlpha: Float,
    ) {
        /** 两 alpha 是否已互补到桌面落位。 */
        val settled: Boolean get() = lockAlpha <= 0f && deskAlpha >= 1f
    }

    /**
     * 求解锁过渡帧。[elapsedMs] 从解锁动画开始计。
     *
     * 起点为锁屏静止态（1.1 / 1 / 0），终点为桌面落位（1.0 / 0 / 1）。
     */
    fun frameAt(elapsedMs: Long): Frame {
        if (elapsedMs <= 0L) return Frame(LOCK_SCALE, 1f, 0f)
        if (elapsedMs >= TRANSITION_MS) return Frame(REST_SCALE, 0f, 1f)
        val t = elapsedMs.toFloat() / TRANSITION_MS
        val e = TRANSITION_EASING.map(t)
        return Frame(
            scale = LOCK_SCALE + (REST_SCALE - LOCK_SCALE) * e,
            lockAlpha = 1f - e,
            deskAlpha = e,
        )
    }

    /** 实时布局里时钟组左边距（像素）。 */
    fun clockLeftPx(density: Float): Float = CLOCK_PADDING_LEFT_DP * density

    /** 实时布局里时钟组上边距（像素）。 */
    fun clockTopPx(density: Float): Float = CLOCK_MARGIN_TOP_DP * density

    /** 烘焙预览图时时钟组左边距（像素）。 */
    fun bakeLeftPx(density: Float): Float = BAKE_CLOCK_LEFT_DP * density

    /** 烘焙预览图时时钟组上边距（像素）。 */
    fun bakeTopPx(density: Float): Float = BAKE_CLOCK_TOP_DP * density

    /** 左上布局反算时钟中心：时间串宽高由调用方按实际字型量得。 */
    fun clockCenterPx(density: Float, timeWidthPx: Float, timeHeightPx: Float): FloatArray =
        floatArrayOf(
            clockLeftPx(density) + timeWidthPx / 2f,
            clockTopPx(density) + timeHeightPx / 2f,
        )
}
