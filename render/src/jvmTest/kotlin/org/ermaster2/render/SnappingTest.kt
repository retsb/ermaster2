package org.ermaster2.render

import org.ermaster2.render.Snapping.Guide
import org.jetbrains.skia.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

class SnappingTest {

    private val other = Rect.makeXYWH(100f, 100f, 200f, 100f) // x 100..300 (center 200), y 100..200 (center 150)

    @Test
    fun `left edge snaps to the left edge of another table`() {
        val r = Snapping.snap(Rect.makeXYWH(104f, 400f, 120f, 80f), listOf(other), tolerance = 6f)
        assertEquals(-4f, r.dx)
        assertEquals(0f, r.dy)
        assertEquals(listOf(Guide(100f, 100f, 100f, 480f)), r.guides)
    }

    @Test
    fun `centers snap and the nearest pair wins`() {
        // center 203 → 200 (3 px) beats right edge 307 → 300 (7 px, outside the tolerance anyway)
        val r = Snapping.snap(Rect.makeXYWH(143f, 400f, 120f, 80f), listOf(other), tolerance = 6f)
        assertEquals(-3f, r.dx)
        assertEquals(listOf(Guide(200f, 100f, 200f, 480f)), r.guides)
    }

    @Test
    fun `both directions snap at once`() {
        // right edge 298 → 300 and top 205 → 200 (bottom of the other)
        val r = Snapping.snap(Rect.makeXYWH(398f - 220f, 205f, 120f, 80f), listOf(other), tolerance = 6f)
        assertEquals(2f, r.dx)
        assertEquals(-5f, r.dy)
        assertEquals(2, r.guides.size)
    }

    @Test
    fun `nothing within the tolerance leaves the position alone`() {
        val r = Snapping.snap(Rect.makeXYWH(500f, 500f, 120f, 80f), listOf(other), tolerance = 6f)
        assertEquals(Snapping.Result(0f, 0f, emptyList()), r)
    }
}
