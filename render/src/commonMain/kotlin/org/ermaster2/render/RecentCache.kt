package org.ermaster2.render

/**
 * Keeps what was used recently: at least the last [size] values, at most twice as many. What was not used while [size] others were
 * gets dropped and handed to [release]. For one thread.
 */
internal class RecentCache<K, V>(private val size: Int, private val release: (V) -> Unit) {
    private var recent = HashMap<K, V>()
    private var older = HashMap<K, V>()

    fun get(key: K, create: () -> V): V {
        recent[key]?.let { return it }
        val value = older.remove(key) ?: create()
        if (recent.size >= size) {
            older.values.forEach(release)
            older = recent
            recent = HashMap()
        }
        recent[key] = value
        return value
    }
}
