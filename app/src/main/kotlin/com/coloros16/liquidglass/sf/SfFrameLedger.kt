package com.coloros16.liquidglass.sf

internal class SfFrameLedger<H : Any, G>(private val hostOf: (G) -> H) {
    private val active = LinkedHashMap<Int, G>()

    fun put(id: Int, geometry: G) {
        active[id] = geometry
    }

    fun remove(id: Int): Boolean = active.remove(id) != null

    fun removeHost(host: H): Boolean = active.values.removeAll { hostOf(it) === host }

    fun snapshot(visible: (H) -> Boolean): List<G> {
        active.values.removeAll { !visible(hostOf(it)) }
        return active.values.toList()
    }

    fun clear() = active.clear()
}
