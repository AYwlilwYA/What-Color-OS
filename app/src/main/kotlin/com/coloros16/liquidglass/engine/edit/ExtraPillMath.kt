package com.coloros16.liquidglass.engine.edit

/**
 * 系统两槽之外的自绘大丸判定与命中。
 *
 * 系统锁屏底部只有 `start_button` / `end_button` 两槽，`PillPlacementApply` 按最左/最右各取一个；
 * 其余启用项必须由自绘层补画，否则「配置 8 个」在真机上只剩 2 个。
 */
object ExtraPillMath {

    /** 与 `PillPlacementApply.apply` 同一条映射：x<0.5 取最左、x>=0.5 取最右。 */
    fun systemSlots(pills: List<PillPlacement>): Pair<PillPlacement?, PillPlacement?> {
        val enabled = pills.filter { it.enabled }
        val left = enabled.filter { it.x < 0.5f }.minByOrNull { it.x }
        val right = enabled.filter { it.x >= 0.5f }.maxByOrNull { it.x }
        return left to right
    }

    /** 需要自绘的大丸（排除两个系统槽），顺序沿用配置顺序。 */
    fun extras(pills: List<PillPlacement>): List<PillPlacement> {
        val (left, right) = systemSlots(pills)
        return pills.filter { it.enabled && it !== left && it !== right }
    }

    /** 点中哪个自绘大丸：圆心距 ≤ 半径算命中，重叠取最近。 */
    fun hit(
        extras: List<PillPlacement>,
        x: Float,
        y: Float,
        widthPx: Float,
        heightPx: Float,
        rect: EditLayoutSolver.Rect,
    ): PillPlacement? {
        if (widthPx <= 0f || heightPx <= 0f) return null
        var best: PillPlacement? = null
        var bestD = Float.MAX_VALUE
        for (pill in extras) {
            if (!EditLayoutSolver.pillRect(pill, widthPx, heightPx, rect)) continue
            val dx = x - rect.centerX
            val dy = y - rect.centerY
            val d2 = dx * dx + dy * dy
            val r = rect.width / 2f
            if (d2 > r * r) continue
            if (d2 < bestD) {
                bestD = d2
                best = pill
            }
        }
        return best
    }
}
