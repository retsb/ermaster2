package org.ermaster2.render

import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.ermaster2.model.Point
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Places all tables of a diagram without positions, e.g. after reading a database.
 *
 * Tables connected by foreign keys are arranged in columns from left to right: parents left of their children
 * (layer = longest path from a table without parent; a table without parent stands right before its first child). A
 * layer much taller than the target height continues in further columns. Within the columns, the order keeps the lines from
 * crossing where it can, and connected tables stand at about the same height; no column reaches beyond the height of the
 * tallest one, so the diagram does not drift down from column to column.
 *
 * No line runs behind a table: a line across several columns gets a free lane in the columns between. It stays straight
 * where nothing is in the way and is led through the lanes with bendpoints otherwise. Fixed anchors are removed. Tables
 * and views without any relationship follow on the right; notes stay where they are.
 */
object AutoArrange {

    /** Lines across more columns run above the diagram: a lane in each column would make very wide diagrams slow. */
    private const val MAX_LANES = 12

    /** Distance of bendpoints from the column beside them, and least distance of a line from a foreign table. */
    private const val PAD = 16
    private const val CLEARANCE = 8f

    fun arrange(diagram: Diagram, style: DiagramStyle, gap: Int = 60, margin: Int = 40): Diagram {
        if (diagram.tables.isEmpty()) return diagram
        val sizes = DiagramLayout.compute(diagram, style).tables.mapValues { (_, box) -> box.rect.width.toInt() to box.rect.height.toInt() }
        val area = sizes.values.sumOf { (w, h) -> (w + gap).toDouble() * (h + gap) }
        val targetHeight = max(sizes.values.maxOf { it.second }, (sqrt(area) * 0.8).toInt())

        val byName = diagram.tables.sortedBy { it.name.lowercase() }
        val links = diagram.relationships.filter { it.parentTableId != it.childTableId && it.parentTableId in sizes && it.childTableId in sizes }
        val connected = links.flatMap { listOf(it.parentTableId, it.childTableId) }.toSet()
        val layers = layers(byName.filter { it.id in connected }, links)
        val rest = byName.filter { !it.isView && it.id !in connected } + byName.filter { it.isView && it.id !in connected }

        val columns = columns(layers, links, sizes, targetHeight, gap)
        val grid = Grid(columns, links, sizes, gap)
        grid.order()
        grid.align()

        // columns side by side, with room for the lines between them
        val position = mutableMapOf<String, Bounds>()
        val left = IntArray(columns.size)
        val right = IntArray(columns.size)
        var x = margin
        columns.forEachIndexed { c, column ->
            left[c] = x
            right[c] = x + column.maxOf { sizes.getValue(it).first }
            x = right[c] + gap * 2
        }
        val routes = Routes(grid, sizes, left, right).all(links)
        // the topmost table or line goes to the margin
        val top = min(grid.top(), routes.values.minOfOrNull { r -> r.minOfOrNull { it.y } ?: Int.MAX_VALUE } ?: Int.MAX_VALUE)
        val down = if (columns.isEmpty()) 0 else margin - top
        grid.tables().forEach { (id, column, y) -> position[id] = Bounds(left[column], y + down) }

        var y = margin
        var width = 0
        for (t in rest) {
            val (w, h) = sizes.getValue(t.id)
            if (y > margin && y + h > margin + targetHeight) {
                x += width + gap
                y = margin
                width = 0
            }
            position[t.id] = Bounds(x, y)
            y += h + gap
            width = max(width, w)
        }
        return diagram.copy(
            tables = diagram.tables.map { t -> position[t.id]?.let { t.copy(bounds = it.copy(width = t.bounds.width, height = t.bounds.height)) } ?: t },
            relationships = diagram.relationships.map { r ->
                r.copy(bendpoints = routes[r.id].orEmpty().map { Point(it.x, it.y + down) }, parentAnchor = null, childAnchor = null)
            },
        )
    }

    /** Tables by layer. A cycle is cut where it is entered a second time. */
    private fun layers(tables: List<Table>, links: List<Relationship>): List<List<Table>> {
        val parents = links.groupBy({ it.childTableId }, { it.parentTableId })
        val children = links.groupBy({ it.parentTableId }, { it.childTableId })
        val layer = mutableMapOf<String, Int>()
        val visiting = mutableSetOf<String>()
        fun layerOf(id: String): Int = layer[id] ?: run {
            if (!visiting.add(id)) return 0
            val l = parents[id].orEmpty().maxOfOrNull { layerOf(it) + 1 } ?: 0
            visiting -= id
            layer[id] = l
            l
        }
        tables.forEach { layerOf(it.id) }
        // a table without parents needs not stand at the far left if its children are further right
        val roots = tables.filter { parents[it.id] == null }.associate { t -> t.id to children.getValue(t.id).minOf { layer.getValue(it) } - 1 }
        layer += roots
        return tables.groupBy { layer.getValue(it.id) }.entries.sortedBy { it.key }.map { it.value }
    }

    /** The layers as columns of about [targetHeight], tables in the order of their parents. */
    private fun columns(layers: List<List<Table>>, links: List<Relationship>, sizes: Map<String, Pair<Int, Int>>, targetHeight: Int, gap: Int): List<List<String>> {
        val parents = links.groupBy({ it.childTableId }, { it.parentTableId })
        val rank = mutableMapOf<String, Double>()
        val result = mutableListOf<List<String>>()
        for (tables in layers) {
            val ordered = tables.sortedBy { t -> parents[t.id].orEmpty().mapNotNull { rank[it] }.takeIf { it.isNotEmpty() }?.average() ?: Double.MAX_VALUE }.map { it.id }
            ordered.forEachIndexed { i, id -> rank[id] = i.toDouble() / ordered.size }
            // as many columns of about the same height as fit the target best: a little too tall is better than split
            val total = ordered.sumOf { sizes.getValue(it).second + gap } - gap
            val limit = total.toDouble() / max(1, (total.toDouble() / targetHeight).roundToInt())
            var column = mutableListOf<String>()
            var height = 0
            for (id in ordered) {
                val h = sizes.getValue(id).second
                if (column.isNotEmpty() && height + h / 2 > limit) {
                    result.add(column)
                    column = mutableListOf()
                    height = 0
                }
                column += id
                height += h + gap
            }
            result.add(column)
        }
        return result
    }

    /** A place in a column: a table, or the lane ([table] = `null`) of the lines that start at one table further left. */
    private class Slot(val table: String?, val column: Int, val height: Int) {
        val before = mutableListOf<Slot>()
        val after = mutableListOf<Slot>()
        var index = 0
        var center = 0.0
    }

    /** The columns with their tables and lanes. */
    private class Grid(columns: List<List<String>>, links: List<Relationship>, sizes: Map<String, Pair<Int, Int>>, private val gap: Int) {
        val slots: List<MutableList<Slot>> = columns.mapIndexed { c, column -> column.map { Slot(it, c, sizes.getValue(it).second) }.toMutableList() }
        val slotOf: Map<String, Slot> = slots.flatten().associateBy { it.table!! }
        private val lanes = mutableMapOf<Pair<String, Int>, Slot>()

        init {
            for (r in links) {
                val (a, b) = ends(r)
                if (a.column == b.column || b.column - a.column > MAX_LANES + 1) continue
                var from = a
                for (c in a.column + 1 until b.column) {
                    // lines from the same table share a lane and fan out behind it
                    val last = from
                    from = lanes.getOrPut(a.table!! to c) { Slot(null, c, 0).also { slots[c] += it; connect(last, it) } }
                }
                connect(from, b)
            }
            // lanes start in the middle: beside many children of the same table nothing else would move them there
            for (column in slots) {
                val (tables, lanes) = column.partition { it.table != null }
                column.clear()
                column += tables.take(tables.size / 2) + lanes + tables.drop(tables.size / 2)
            }
        }

        /** The tables of a line, the left one first. */
        fun ends(r: Relationship): Pair<Slot, Slot> {
            val a = slotOf.getValue(r.parentTableId)
            val b = slotOf.getValue(r.childTableId)
            return if (a.column <= b.column) a to b else b to a
        }

        fun lane(from: Slot, column: Int): Slot = lanes.getValue(from.table!! to column)

        private fun connect(a: Slot, b: Slot) {
            a.after += b
            b.before += a
        }

        private fun number() = slots.forEach { column -> column.forEachIndexed { i, s -> s.index = i } }

        /** Orders every column by the neighbours of its slots, back and forth, and keeps the order with the fewest crossings. */
        fun order() {
            number()
            var best = slots.map { it.toList() }
            var fewest = Long.MAX_VALUE
            repeat(ORDER_ROUNDS) { round ->
                val forward = round % 2 == 0
                for (c in if (forward) slots.indices else slots.indices.reversed()) {
                    val size = slots[c].size
                    val key = slots[c].associateWith { s ->
                        val near = if (forward) s.before else s.after
                        if (near.isEmpty()) (s.index + 0.5) / size else near.map { (it.index + 0.5) / slots[it.column].size }.average()
                    }
                    slots[c].sortBy { key.getValue(it) }
                    slots[c].forEachIndexed { i, s -> s.index = i }
                }
                val crossings = (0 until slots.size - 1).sumOf { crossings(it) }
                if (crossings < fewest) {
                    fewest = crossings
                    best = slots.map { it.toList() }
                }
            }
            slots.forEachIndexed { c, column ->
                column.clear()
                column += best[c]
            }
            number()
        }

        /** Crossings of the lines between a column and the next: pairs in opposite order, counted in a Fenwick tree. */
        private fun crossings(c: Int): Long {
            val targets = slots[c].flatMap { s -> s.after.map { it.index }.sorted() }
            val tree = IntArray(slots[c + 1].size + 1)
            var count = 0L
            targets.forEachIndexed { seen, t ->
                var i = t + 1
                var notAbove = 0
                while (i > 0) {
                    notAbove += tree[i]
                    i -= i and -i
                }
                count += seen - notAbove
                i = t + 1
                while (i < tree.size) {
                    tree[i]++
                    i += i and -i
                }
            }
            return count
        }

        private fun distance(a: Slot, b: Slot): Double {
            val between = if (a.table != null && b.table != null) gap else if (a.table == null && b.table == null) LANE_GAP else TABLE_LANE_GAP
            return (a.height + b.height) / 2.0 + between
        }

        /** Heights: every slot as close as possible to the middle of its neighbours, in the order found. */
        fun align() {
            val height = slots.maxOfOrNull { extent(it) } ?: return
            for (column in slots) {
                var y = (column.first().height - extent(column)) / 2
                column.forEachIndexed { i, s ->
                    if (i > 0) y += distance(column[i - 1], s)
                    s.center = y
                }
            }
            repeat(ALIGN_ROUNDS) { round ->
                val forward = round % 2 == 0
                for (c in if (forward) slots.indices else slots.indices.reversed()) {
                    place(slots[c], height) { s ->
                        val near = if (round >= ALIGN_ROUNDS - 2) s.before + s.after else if (forward) s.before else s.after
                        if (near.isEmpty()) s.center else near.sumOf { it.center } / near.size
                    }
                }
            }
        }

        /** Height of a column from the top of its first slot to the bottom of its last one, without spare room. */
        private fun extent(column: List<Slot>): Double =
            column.zipWithNext().sumOf { (a, b) -> distance(a, b) } + (column.first().height + column.last().height) / 2.0

        /**
         * The positions nearest to the wished ones that keep order and distances (pool adjacent violators) and stay within
         * [height] around 0.
         */
        private fun place(column: List<Slot>, height: Double, wish: (Slot) -> Double) {
            val offset = DoubleArray(column.size)
            for (i in 1 until column.size) offset[i] = offset[i - 1] + distance(column[i - 1], column[i])
            val sums = DoubleArray(column.size)
            val counts = IntArray(column.size)
            var blocks = 0
            column.forEachIndexed { i, s ->
                sums[blocks] = wish(s) - offset[i]
                counts[blocks++] = 1
                while (blocks > 1 && sums[blocks - 2] / counts[blocks - 2] >= sums[blocks - 1] / counts[blocks - 1]) {
                    blocks--
                    sums[blocks - 1] += sums[blocks]
                    counts[blocks - 1] += counts[blocks]
                }
            }
            val lowest = (column.first().height - height) / 2
            val highest = max(lowest, (height - column.last().height) / 2 - offset.last())
            var i = 0
            for (b in 0 until blocks) {
                val start = (sums[b] / counts[b]).coerceIn(lowest, highest)
                repeat(counts[b]) { column[i].center = start + offset[i++] }
            }
        }

        fun topOf(s: Slot): Int = (s.center - s.height / 2.0).roundToInt()

        fun top(): Int = slotOf.values.minOfOrNull { topOf(it) } ?: 0

        /** Every table with its column and top edge. */
        fun tables(): List<Triple<String, Int, Int>> = slotOf.map { (id, s) -> Triple(id, s.column, topOf(s)) }
    }

    private const val ORDER_ROUNDS = 12
    private const val ALIGN_ROUNDS = 12
    private const val LANE_GAP = 14
    private const val TABLE_LANE_GAP = 24

    private class Box(val table: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val center = Point(((left + right) / 2).roundToInt(), ((top + bottom) / 2).roundToInt())

        /** Whether the line from [a] to [b] comes closer than the clearance. */
        fun touches(a: Point, b: Point): Boolean {
            var from = 0f
            var to = 1f
            fun clip(start: Int, delta: Int, low: Float, high: Float): Boolean {
                if (delta == 0) return start > low && start < high
                val t1 = (low - start) / delta
                val t2 = (high - start) / delta
                from = max(from, min(t1, t2))
                to = min(to, max(t1, t2))
                return from < to
            }
            return clip(a.x, b.x - a.x, left - CLEARANCE, right + CLEARANCE) && clip(a.y, b.y - a.y, top - CLEARANCE, bottom + CLEARANCE)
        }
    }

    /** Bendpoints of the lines, from the parent to the child. */
    private class Routes(private val grid: Grid, sizes: Map<String, Pair<Int, Int>>, private val left: IntArray, private val right: IntArray) {
        private val boxes = grid.slots.mapIndexed { c, column ->
            column.filter { it.table != null }.map { s ->
                val (w, h) = sizes.getValue(s.table!!)
                val top = grid.topOf(s)
                Box(s.table, left[c].toFloat(), top.toFloat(), (left[c] + w).toFloat(), (top + h).toFloat())
            }
        }
        private val boxOf = boxes.flatten().associateBy { it.table }
        private var above = 0

        fun all(links: List<Relationship>): Map<String, List<Point>> = links.associate { r ->
            val (a, b) = grid.ends(r)
            val points = route(a, b)
            r.id to if (a.table == r.parentTableId) points else points.reversed()
        }

        private fun route(a: Slot, b: Slot): List<Point> {
            val from = boxOf.getValue(a.table!!).center
            val to = boxOf.getValue(b.table!!).center
            val out = right[a.column] + PAD
            if (a.column == b.column) return shorten(listOf(from, Point(out, from.y), Point(out, to.y), to), a, b)
            val into = left[b.column] - PAD
            if (b.column - a.column > MAX_LANES + 1) {
                val y = grid.top() - PAD - LANE_GAP * (above++ % MAX_LANES)
                return listOf(Point(out, from.y), Point(out, y), Point(into, y), Point(into, to.y))
            }
            val lanes = (a.column + 1 until b.column).flatMap { c ->
                val y = grid.lane(a, c).center.roundToInt()
                listOf(Point(left[c] - PAD, y), Point(right[c] + PAD, y))
            }
            return shorten(listOf(from, Point(out, from.y)) + lanes + Point(into, to.y) + to, a, b)
        }

        /** Leaves out every point of the free path that the line can pass by; without the ends in the tables. */
        private fun shorten(path: List<Point>, a: Slot, b: Slot): List<Point> {
            val others = (a.column..b.column).flatMap { boxes[it] }.filter { it.table != a.table && it.table != b.table }
            val result = mutableListOf<Point>()
            var i = 0
            while (i < path.size - 1) {
                var next = path.size - 1
                while (next > i + 1 && others.any { it.touches(path[i], path[next]) }) next--
                i = next
                if (i < path.size - 1) result += path[i]
            }
            return result
        }
    }
}
