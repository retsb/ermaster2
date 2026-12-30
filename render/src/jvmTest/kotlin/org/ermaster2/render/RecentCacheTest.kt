package org.ermaster2.render

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class RecentCacheTest {
    private val created = mutableListOf<String>()
    private val released = mutableListOf<String>()
    private val cache = RecentCache<String, String>(2) { released += it }

    private fun use(vararg keys: String) = keys.forEach { key -> assertEquals(key, cache.get(key) { key.also { created += it } }) }

    @Test
    fun `a value is created once while it is in use`() {
        use("a", "b", "a", "c", "a", "d", "a", "e", "a")
        assertEquals(listOf("a", "b", "c", "d", "e"), created)
        assertEquals(1, created.count { it == "a" })
    }

    @Test
    fun `what was not used for long is released once and created anew when needed`() {
        use("a", "b", "c", "d", "e")
        assertEquals(listOf("a", "b"), released.sorted())
        use("a")
        assertEquals(2, created.count { it == "a" })
        assertEquals(1, released.count { it == "a" })
    }

    @Test
    fun `never more than twice the size is kept`() {
        repeat(100) { use("k$it") }
        assertEquals(true, created.size - released.size in 2..4)
        assertEquals(released.size, released.distinct().size)
    }
}
