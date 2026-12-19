package com.coloros16.liquidglass.engine

// 需要系统原生大卡的活动沿用原有胶囊和触摸入口。
internal class SeedlingNativeOwnership {
    private val transit = mutableSetOf<String>()
    private val interactive = mutableSetOf<String>()
    private var systemCapsule = false
    private var unknownPluginVisible = false

    fun update(id: String, category: String, label: String, nativePanel: Boolean = false) {
        if (nativePanel) interactive.add(id) else interactive.remove(id)
        val type = category.lowercase()
        val metro = "metro" in type || "subway" in type || "地铁" in label ||
            "轨道交通" in label || ("到站" in label && ("站" in label.removeSuffix("到站") || "乘车" in label))
        if (metro) transit.add(id) else transit.remove(id)
    }

    fun clearTransit() {
        transit.clear()
        interactive.clear()
    }
    fun remove(id: String) {
        transit.remove(id)
        interactive.remove(id)
    }
    fun setSystem(visible: Boolean) { systemCapsule = visible }
    fun unknownVisible(visible: Boolean) { unknownPluginVisible = visible }

    fun useNative(current: SeedlingActivity?): Boolean =
        unknownPluginVisible || transit.isNotEmpty() || (current != null && current.id in interactive) ||
            (systemCapsule && current?.id == SeedlingStatusPolicy.CHARGING_ID)

    fun clear() {
        clearTransit()
        systemCapsule = false
        unknownPluginVisible = false
    }

    companion object {
        // 面板请求和真实交互树交由插件持有，纯图文模板仍由胶囊渲染。
        fun needsPanel(requested: Boolean, provider: Boolean, tree: Boolean, panelActions: Boolean,
                       interactions: Boolean): Boolean =
            requested || panelActions || (provider && (tree || interactions))
    }
}
