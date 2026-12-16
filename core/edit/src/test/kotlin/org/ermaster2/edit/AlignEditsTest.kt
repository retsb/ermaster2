package org.ermaster2.edit

import org.ermaster2.edit.AlignEdits.Alignment
import org.ermaster2.edit.AlignEdits.Box
import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AlignEditsTest {

    private val d = Diagram(
        tables = listOf(Table("a", "a", Bounds(10, 10)), Table("b", "b", Bounds(200, 50)), Table("c", "c", Bounds(90, 300))),
        notes = listOf(Note("n", "x", Bounds(500, 0, 80, 40))),
    )
    private val boxes = mapOf("a" to Box(10, 10, 100, 60), "b" to Box(200, 50, 160, 100), "c" to Box(90, 300, 120, 80))

    private fun Diagram.at(id: String) = (table(id)?.bounds ?: notes.first { it.id == id }.bounds).let { it.x to it.y }

    @Test
    fun `align to the reference element`() {
        val left = AlignEdits.align(d, boxes, "b", Alignment.LEFT)
        assertEquals(listOf(200 to 10, 200 to 50, 200 to 300), listOf("a", "b", "c").map { left.at(it) })
        val right = AlignEdits.align(d, boxes, "b", Alignment.RIGHT)
        assertEquals(listOf(260 to 10, 200 to 50, 240 to 300), listOf("a", "b", "c").map { right.at(it) })
        val middle = AlignEdits.align(d, boxes, "a", Alignment.MIDDLE)
        assertEquals(listOf(10 to 10, 200 to -10, 90 to 0), listOf("a", "b", "c").map { middle.at(it) })
    }

    @Test
    fun `without a reference the bounding box counts`() {
        val top = AlignEdits.align(d, boxes, null, Alignment.TOP)
        assertEquals(listOf(10 to 10, 200 to 10, 90 to 10), listOf("a", "b", "c").map { top.at(it) })
        val bottom = AlignEdits.align(d, boxes, null, Alignment.BOTTOM)
        assertEquals(listOf(10 to 320, 200 to 280, 90 to 300), listOf("a", "b", "c").map { bottom.at(it) })
        // bounding box 10..360, center 185
        val center = AlignEdits.align(d, boxes, null, Alignment.CENTER)
        assertEquals(listOf(135 to 10, 105 to 50, 125 to 300), listOf("a", "b", "c").map { center.at(it) })
    }

    @Test
    fun `same width as the reference or the widest`() {
        val withNote = boxes + ("n" to Box(500, 0, 80, 40))
        val same = AlignEdits.sameWidth(d, withNote, "c")
        assertEquals(listOf(120, 120, 120), listOf("a", "b", "c").map { same.table(it)!!.bounds.width })
        assertEquals(Bounds(500, 0, 120, 40), same.notes.single().bounds)
        assertEquals(160, AlignEdits.sameWidth(d, boxes, null).table("a")!!.bounds.width)
    }

    @Test
    fun `distribute with equal gaps between the outermost elements`() {
        // horizontally by center: a (60), c (150), b (280); span 10..360 = 350, widths 380 → gap -15
        val h = AlignEdits.distribute(d, boxes, horizontal = true)
        assertEquals(listOf(10 to 10, 95 to 300, 200 to 50), listOf("a", "c", "b").map { h.at(it) })
        // vertically: a (40), b (100), c (340); span 10..380 = 370, heights 240 → gap 65
        val v = AlignEdits.distribute(d, boxes, horizontal = false)
        assertEquals(listOf(10 to 10, 200 to 135, 90 to 300), listOf("a", "b", "c").map { v.at(it) })
        assertSame(d, AlignEdits.distribute(d, boxes - "c", horizontal = true))
    }
}
