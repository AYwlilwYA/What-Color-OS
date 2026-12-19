package com.coloros16.liquidglass.engine

// 需要系统原生大卡的活动沿用原有胶囊和触摸入口。
internal class SeedlingNativeOwnership {
    private val transit = mutableSetOf<String>()
    private var systemCapsule = false
    private var unknownPluginVisible = false

    fun update(id: String, category: String, label: String) {
        val type = category.lowercase()
        val metro = "metro" in type || "subway" in type || "地铁" in label ||
            "轨道交通" in label || ("到站" in label && ("站" in label.removeSuffix("到站") || "乘车" in label))
        if (metro) transit.add(id) else transit.remove(id)
    }

    fun clearTransit() { transit.clear() }
    fun remove(id: String) { transit.remove(id) }
    fun setSystem(visible: Boolean) { systemCapsule = visible }
    fun unknownVisible(visible: Boolean) { unknownPluginVisible = visible }

    fun useNative(current: SeedlingActivity?): Boolean =
        unknownPluginVisible || transit.isNotEmpty() ||
            (systemCapsule && current?.id == SeedlingStatusPolicy.CHARGING_ID)

    fun clear() {
        transit.clear()
        systemCapsule = false
        unknownPluginVisible = false
    }
}
