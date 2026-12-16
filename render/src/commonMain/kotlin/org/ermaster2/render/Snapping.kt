package org.ermaster2.render

import org.jetbrains.skia.Rect
import kotlin.math.abs

/**
 * Snapping while dragging: edges and centers of the moved elements snap to edges and centers of the others.
 * Works in model coordinates; the caller converts the tolerance from screen pixels.
 */
object Snapping {

    /** Guide line to draw while dragging, from (x1, y1) to (x2, y2). */
    data class Guide(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    /** Correction of the drag offset and the guides that show what the elements snapped to. */
    data class Result(val dx: Float, val dy: Float, val guides: List<Guide>)

    /**
     * [moving] is the bounding box of the dragged elements at their current (unsnapped) position, [others] are the
     * boxes of the elements that stay. Horizontally and vertically the nearest pair within [tolerance] wins.
     */
    fun snap(moving: Rect, others: List<Rect>, tolerance: Float): Result {
        fun xs(r: Rect) = listOf(r.left, (r.left + r.right) / 2, r.right)
        fun ys(r: Rect) = listOf(r.top, (r.top + r.bottom) / 2, r.bottom)
        fun nearest(own: List<Float>, theirs: List<Float>): Float? =
            own.flatMap { m -> theirs.map { it - m } }.filter { abs(it) <= tolerance }.minByOrNull { abs(it) }

        val dx = nearest(xs(moving), others.flatMap(::xs)) ?: 0f
        val dy = nearest(ys(moving), others.flatMap(::ys)) ?: 0f
        val snapped = Rect.makeLTRB(moving.left + dx, moving.top + dy, moving.right + dx, moving.bottom + dy)

        // a guide for every edge or center that now lines up with another element (snapped or exact already)
        val guides = mutableListOf<Guide>()
        for (x in xs(snapped)) {
            val hits = others.filter { o -> xs(o).any { abs(it - x) < 0.5f } }
            if (hits.isNotEmpty()) guides += Guide(x, minOf(snapped.top, hits.minOf { it.top }), x, maxOf(snapped.bottom, hits.maxOf { it.bottom }))
        }
        for (y in ys(snapped)) {
            val hits = others.filter { o -> ys(o).any { abs(it - y) < 0.5f } }
            if (hits.isNotEmpty()) guides += Guide(minOf(snapped.left, hits.minOf { it.left }), y, maxOf(snapped.right, hits.maxOf { it.right }), y)
        }
        return Result(dx, dy, guides)
    }
}
