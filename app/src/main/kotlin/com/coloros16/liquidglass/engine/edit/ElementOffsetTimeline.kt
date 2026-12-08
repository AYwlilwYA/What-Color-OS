package com.coloros16.liquidglass.engine.edit

import com.coloros16.liquidglass.engine.SceneState
import com.coloros16.liquidglass.engine.SystemSceneMotion
import com.coloros16.liquidglass.engine.TransitionEdge
import com.coloros16.liquidglass.engine.from
import com.coloros16.liquidglass.engine.to

/**
 * 元素偏移的边内插值口径：静止取该态偏移，边内按钟曲线在两端偏移间过渡。
 *
 * 端点必须与静止帧逐值相等（t=0 落 `edge.from`、t=1 落 `edge.to`），
 * 否则落位那一帧会横跳；预览与 hook 共用这一份，不各自再写一套。
 */
object ElementOffsetTimeline {

    fun at(from: ElementOffset, to: ElementOffset, t: Float): ElementOffset {
        if (from == to) return from
        val k = t.coerceIn(0f, 1f)
        return ElementOffset(
            from.dx + (to.dx - from.dx) * k,
            from.dy + (to.dy - from.dy) * k,
        )
    }

    /** 有向边按钟曲线插值；静止态直接取 [state] 的偏移。 */
    fun along(
        edge: TransitionEdge?,
        t: Float,
        state: SceneState,
        offsetOf: (SceneState) -> ElementOffset,
    ): ElementOffset {
        if (edge == null) return offsetOf(state)
        val from = offsetOf(edge.from)
        val to = offsetOf(edge.to)
        if (from == to) return from
        val k = SystemSceneMotion.clockCurve(edge).map(t.coerceIn(0f, 1f))
        return ElementOffset(
            from.dx + (to.dx - from.dx) * k,
            from.dy + (to.dy - from.dy) * k,
        )
    }
}
