package com.coloros16.liquidglass.engine

/**
 * 多卡入场错峰求值（纯 JVM，App 预览与 hook 共用）。
 * 每张卡拥有自己的入场进度：首卡跟随主形变，后续卡按序延后，避免所有卡同起同落。
 */
object SeedlingCardReveal {

    /** 相邻两张卡的入场起点间隔（占 morph 全程的比例）。 */
    const val STAGGER = 0.09f

    /** 单张卡从入场到落位的 morph 跨度；与 [START_CAP] 之和不超过 1，保证收盘时末位卡真落位。 */
    const val SPAN = 0.55f

    /** 入场起点上限，防止活动过多时末位卡永不出现。 */
    private const val START_CAP = 0.45f

    /** 第 index 张卡（0 起）在总进度 morph 下的入场进度：0=未入场，1=落位。 */
    fun progress(morph: Float, index: Int): Float {
        if (morph <= 0f) return 0f
        val start = (index.coerceAtLeast(0) * STAGGER).coerceAtMost(START_CAP)
        val raw = ((morph - start) / SPAN).coerceIn(0f, 1f)
        return raw * raw * (3f - 2f * raw)
    }

    /** 入场期相对落位的纵向偏移（px）：未入场时下沉 slidePx，落位归零。 */
    fun slideOffsetPx(progress: Float, slidePx: Float): Float =
        (1f - progress.coerceIn(0f, 1f)) * slidePx
}
