package org.ermaster2.render

import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Places all tables of a diagram without positions, e.g. after reading a database.
 *
 * Tables connected by foreign keys are arranged in columns from left to right: parents left of their children
 * (layer = longest path from a table without parent). Within a column, tables follow the order of their parents to
 * keep lines short; a column taller than the target height continues in a further column. Tables without any
 * relationship and views follow on the right. Bendpoints and fixed anchors of lines no longer fit and are removed;
 * notes stay where they are.
 */
object AutoArrange {

    fun arrange(diagram: Diagram, style: DiagramStyle, gap: Int = 60, margin: Int = 40): Diagram {
        if (diagram.tables.isEmpty()) return diagram
        val sizes = DiagramLayout.compute(diagram, style).tables.mapValues { (_, box) -> box.rect.width.toInt() to box.rect.height.toInt() }
        val links = diagram.relationships.filter { it.parentTableId != it.childTableId }
        val parents = links.groupBy({ it.childTableId }, { it.parentTableId })
        val connected = links.flatMap { listOf(it.parentTableId, it.childTableId) }.toSet()
        val byName = diagram.tables.sortedBy { it.name.lowercase() }

        // layer: longest path from a root; a cycle is cut where it is entered a second time
        val layer = mutableMapOf<String, Int>()
        val visiting = mutableSetOf<String>()
        fun layerOf(id: String): Int = layer[id] ?: run {
            if (!visiting.add(id)) return 0
            val l = parents[id].orEmpty().maxOfOrNull { layerOf(it) + 1 } ?: 0
            visiting -= id
            layer[id] = l
            l
        }
        val tables = byName.filter { !it.isView && it.id in connected }
        tables.forEach { layerOf(it.id) }
        val layers = tables.groupBy { layer.getValue(it.id) }.entries.sortedBy { it.key }.map { it.value }
        val rest = byName.filter { !it.isView && it.id !in connected } + byName.filter { it.isView }

        val area = sizes.values.sumOf { (w, h) -> (w + gap).toDouble() * (h + gap) }
        val targetHeight = max(sizes.values.maxOf { it.second }, (sqrt(area) * 0.8).toInt())

        val position = mutableMapOf<String, Bounds>()
        val rank = mutableMapOf<String, Double>()
        var x = margin

        /** Stacks the tables in columns starting at [x]; a column ends at the target height. */
        fun place(ids: List<String>) {
            var y = margin
            var width = 0
            ids.forEach { id ->
                val (w, h) = sizes.getValue(id)
                if (y > margin && y + h > margin + targetHeight) {
                    x += width + gap
                    y = margin
                    width = 0
                }
                position[id] = Bounds(x, y)
                rank[id] = rank.size.toDouble()
                y += h + gap
                width = max(width, w)
            }
            x += width + gap * 2
        }
        for (l in layers) {
            // order of the parents: the average position of a table's parents in the columns to the left
            val ordered = l.sortedBy { t -> parents[t.id].orEmpty().mapNotNull { rank[it] }.takeIf { it.isNotEmpty() }?.average() ?: Double.MAX_VALUE }
            place(ordered.map { it.id })
        }
        if (rest.isNotEmpty()) place(rest.map { it.id })
        return diagram.copy(
            tables = diagram.tables.map { t -> position[t.id]?.let { t.copy(bounds = it.copy(width = t.bounds.width, height = t.bounds.height)) } ?: t },
            relationships = diagram.relationships.map { it.copy(bendpoints = emptyList(), parentAnchor = null, childAnchor = null) },
        )
    }
}
