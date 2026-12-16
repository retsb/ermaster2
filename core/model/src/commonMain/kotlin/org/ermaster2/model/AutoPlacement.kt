package org.ermaster2.model

/**
 * Places tables and notes that have no position yet (e.g. written by hand or by an AI without coordinates)
 * in rows below the existing content. Sizes are estimated; the rendering computes the real ones.
 */
object AutoPlacement {
    private const val GAP = 60
    private const val ROW_WIDTH = 1400
    private const val TABLE_WIDTH = 220
    private const val NOTE_WIDTH = 180
    private const val NOTE_HEIGHT = 90

    /** Estimated size of a table, enough to keep placed elements apart. */
    fun estimatedSize(t: Table): Pair<Int, Int> =
        (t.bounds.width ?: TABLE_WIDTH) to (t.bounds.height ?: (30 + 18 * t.columns.size.coerceAtLeast(1) + 8))

    /** Moves the tables and notes in [ids] to free places; all others stay where they are. */
    fun place(d: Diagram, ids: Set<String>): Diagram {
        if (ids.isEmpty()) return d
        val fixedTables = d.tables.filter { it.id !in ids }
        val fixedNotes = d.notes.filter { it.id !in ids }
        val bottoms = fixedTables.map { it.bounds.y + estimatedSize(it).second } +
            fixedNotes.map { it.bounds.y + (it.bounds.height ?: NOTE_HEIGHT) }
        val left = (fixedTables.map { it.bounds.x } + fixedNotes.map { it.bounds.x }).minOrNull() ?: 0
        var x = left
        var y = (bottoms.maxOrNull()?.plus(GAP)) ?: 0
        var rowHeight = 0
        val placed = mutableMapOf<String, Bounds>()

        fun next(id: String, w: Int, h: Int, keep: Bounds) {
            if (x > left && x + w > left + ROW_WIDTH) {
                x = left
                y += rowHeight + GAP
                rowHeight = 0
            }
            placed[id] = keep.copy(x = x, y = y)
            x += w + GAP
            rowHeight = maxOf(rowHeight, h)
        }
        d.tables.filter { it.id in ids }.forEach { t -> estimatedSize(t).let { (w, h) -> next(t.id, w, h, t.bounds) } }
        d.notes.filter { it.id in ids }.forEach { n -> next(n.id, n.bounds.width ?: NOTE_WIDTH, n.bounds.height ?: NOTE_HEIGHT, n.bounds) }

        return d.copy(
            tables = d.tables.map { t -> placed[t.id]?.let { t.copy(bounds = it) } ?: t },
            notes = d.notes.map { n -> placed[n.id]?.let { n.copy(bounds = it) } ?: n },
        )
    }
}
