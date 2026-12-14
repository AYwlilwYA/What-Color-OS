package com.coloros16.liquidglass.plugin

/** 一个扩展点一张表。仅注册随宿主构建的实现，持久化稳定 ID 而非位置。 */
internal class PluginRegistry<T : Any>(val default: Entry<T>, vararg plugins: Entry<T>) {
    data class Entry<T : Any>(val id: String, val title: String, val implementation: T)

    val entries = listOf(default, *plugins)
    private val byId = entries.associateBy { it.id }

    init {
        require(byId.size == entries.size) { "Duplicate plugin ID" }
        require(entries.all { it.id.isNotBlank() && it.title.isNotBlank() })
    }

    fun resolve(id: String?): Entry<T> = byId[id] ?: default
}
