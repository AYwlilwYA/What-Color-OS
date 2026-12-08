package com.coloros16.liquidglass.engine

/**
 * 键控的小容量图层缓存，按最近使用淘汰。
 *
 * 同一效果会被多个图层按各自的绘制缩放请求：单槽会让后完成的一张覆盖另一张，
 * 先画的一方只能拿到密度不符的旧层。缓存保留最近几档，读写都在锁内。
 */
class KeyedSlotCache<V>(private val maxEntries: Int = 3) {

    private val map = object : LinkedHashMap<String, V>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>): Boolean =
            size > maxEntries
    }

    fun get(key: String): V? = synchronized(map) { map[key] }

    fun put(key: String, value: V) {
        synchronized(map) { map[key] = value }
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }

    fun size(): Int = synchronized(map) { map.size }

    /** 最近使用且键以 [prefix] 开头、[usable] 为真的一项；没有返回 null。 */
    fun latestWithPrefix(prefix: String, usable: (V) -> Boolean): Pair<String, V>? =
        synchronized(map) {
            var found: Pair<String, V>? = null
            for ((key, value) in map) {
                if (key.startsWith(prefix) && usable(value)) found = key to value
            }
            found
        }
}
