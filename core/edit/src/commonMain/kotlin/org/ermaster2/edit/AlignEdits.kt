package org.ermaster2.edit

import kotlin.math.roundToInt
import org.ermaster2.model.Diagram

/**
 * Aligning, sizing and distributing tables and notes. Sizes come from the layout (a table's width usually follows its
 * content), so the caller passes the drawn boxes of the elements involved.
 */
object AlignEdits {

    /** Drawn position and size of a table or note. */
    data class Box(val x: Int, val y: Int, val width: Int, val height: Int) {
        val right: Int get() = x + width
        val bottom: Int get() = y + height
        val centerX: Int get() = x + width / 2
        val centerY: Int get() = y + height / 2
    }

    enum class Alignment { LEFT, CENTER, RIGHT, TOP, MIDDLE, BOTTOM }

    /**
     * Aligns the elements of [boxes] to [reference] (an ID in [boxes]); without a reference to the bounding box of all,
     * e.g. LEFT = leftmost edge, CENTER = center of the bounding box.
     */
    fun align(d: Diagram, boxes: Map<String, Box>, reference: String?, alignment: Alignment): Diagram {
        if (boxes.size < 2) return d
        val target = boxes[reference] ?: Box(
            boxes.values.minOf { it.x }, boxes.values.minOf { it.y },
            boxes.values.maxOf { it.right } - boxes.values.minOf { it.x }, boxes.values.maxOf { it.bottom } - boxes.values.minOf { it.y },
        )
        return boxes.entries.fold(d) { acc, (id, b) ->
            val dx = when (alignment) {
                Alignment.LEFT -> target.x - b.x
                Alignment.CENTER -> target.centerX - b.centerX
                Alignment.RIGHT -> target.right - b.right
                else -> 0
            }
            val dy = when (alignment) {
                Alignment.TOP -> target.y - b.y
                Alignment.MIDDLE -> target.centerY - b.centerY
                Alignment.BOTTOM -> target.bottom - b.bottom
                else -> 0
            }
            DiagramEdits.moveNodes(acc, setOf(id), dx, dy)
        }
    }

    /**
     * Gives all elements the width of [reference] (without a reference: the widest). A table does not become narrower
     * than its content; notes keep their height.
     */
    fun sameWidth(d: Diagram, boxes: Map<String, Box>, reference: String?): Diagram {
        if (boxes.size < 2) return d
        val width = boxes[reference]?.width ?: boxes.values.maxOf { it.width }
        return d.copy(
            tables = d.tables.map { t -> if (t.id in boxes) t.copy(bounds = t.bounds.copy(width = width)) else t },
            notes = d.notes.map { n -> if (n.id in boxes) n.copy(bounds = n.bounds.copy(width = width, height = boxes.getValue(n.id).height)) else n },
        )
    }

    /**
     * Distributes at least three elements with equal gaps between them: the outermost ones (by center) stay,
     * the others are placed in between in their current order. [horizontal] = along x, otherwise along y.
     */
    fun distribute(d: Diagram, boxes: Map<String, Box>, horizontal: Boolean): Diagram {
        if (boxes.size < 3) return d
        val sorted = boxes.entries.sortedBy { if (horizontal) it.value.centerX else it.value.centerY }
        fun start(b: Box) = if (horizontal) b.x else b.y
        fun size(b: Box) = if (horizontal) b.width else b.height
        val first = sorted.first().value
        val last = sorted.last().value
        val span = start(last) + size(last) - start(first)
        val gap = (span - sorted.sumOf { size(it.value) }).toDouble() / (sorted.size - 1)
        var position = start(first).toDouble()
        return sorted.fold(d) { acc, (id, b) ->
            val delta = position.roundToInt() - start(b)
            position += size(b) + gap
            if (horizontal) DiagramEdits.moveNodes(acc, setOf(id), delta, 0) else DiagramEdits.moveNodes(acc, setOf(id), 0, delta)
        }
    }
}
