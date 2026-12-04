package com.coloros16.liquidglass.hook.aod

import com.coloros16.liquidglass.engine.SeedlingKind
import com.coloros16.liquidglass.engine.edit.AodSceneCapsule
import com.coloros16.liquidglass.hook.SeedlingIslandWindow
import com.coloros16.liquidglass.log.Lg

/**
 * 息屏场景胶囊的数据源：取系统流体云当前主岛事件（出行 / 外卖等实时活动）。
 *
 * 只读主岛字段，无轮询；内容变化才打日志。
 */
object AodSceneInfoFeed {

    private const val TAG = "LgAod"

    @Volatile
    private var lastKey: String? = null

    fun capsule(): AodSceneCapsule? {
        val activity = SeedlingIslandWindow.activity
        if (activity == null || activity.kind != SeedlingKind.LIVE_UPDATE) {
            publish(null)
            return null
        }
        val expanded = activity.expanded
        val percent = expanded.progress?.fraction?.let { (it * 100f).toInt() }
            ?: expanded.progressFraction?.let { (it * 100f).toInt() }
        val capsule = AodSceneCapsule.compose(
            title = expanded.title,
            subtitle = expanded.subtitle,
            body = expanded.body,
            compact = activity.compact.label,
            progressPercent = percent,
        )
        publish(capsule, activity.kind)
        return capsule
    }

    private fun publish(capsule: AodSceneCapsule?, kind: SeedlingKind? = null) {
        val key = capsule?.let { "${it.title}|${it.subtitle}|${it.progressPercent}" }
        if (key == lastKey) return
        lastKey = key
        Lg.i(TAG, "aod-scene-info kind=$kind title=${capsule?.title} sub=${capsule?.subtitle}")
    }
}
