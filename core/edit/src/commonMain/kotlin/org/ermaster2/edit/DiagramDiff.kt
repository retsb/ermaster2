package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.Translated
import org.ermaster2.model.Txt

/** What changed between two states of a diagram, by element ID (tables and views, notes, relationships, categories, note connections, own SQL). */
data class DiagramDiff(
    val added: Set<String>,
    val changed: Set<String>,
    val removed: Set<String>,
    /** Parts of the summary (also what belongs to no element: default schema, export options) in every language, so that it follows the UI language. */
    private val parts: List<Translated>,
) {
    /** Short description in the current language, e.g. "+2 Tabelle(n), 1 Tabelle(n) geändert, −1 Beziehung(en)". */
    val summary: String get() = parts.joinToString(", ") { it.text }.ifEmpty { Txt.diagramDiff.noChanges }

    /** Elements to highlight in the new state. */
    val highlighted: Set<String> get() = added + changed
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty() && parts.isEmpty()

    companion object {
        fun of(before: Diagram, after: Diagram): DiagramDiff {
            val added = mutableSetOf<String>()
            val changed = mutableSetOf<String>()
            val removed = mutableSetOf<String>()
            val parts = mutableListOf<Translated>()

            /** [what]: the kind of element in the plural form of the summary, e.g. "Tabelle(n)". */
            fun <T> compare(old: List<T>, new: List<T>, id: (T) -> String, what: () -> String) {
                val o = old.associateBy(id)
                val n = new.associateBy(id)
                val a = n.keys - o.keys
                val r = o.keys - n.keys
                val c = n.keys.intersect(o.keys).filter { o[it] != n[it] }
                added += a; removed += r; changed += c
                if (a.isNotEmpty()) parts += Translated.of { Txt.diagramDiff.added(count = a.size, what = what()) }
                if (c.isNotEmpty()) parts += Translated.of { Txt.diagramDiff.changed(count = c.size, what = what()) }
                if (r.isNotEmpty()) parts += Translated.of { Txt.diagramDiff.removed(count = r.size, what = what()) }
            }
            compare(before.tables, after.tables, { it.id }) { Txt.diagramDiff.tables }
            compare(before.relationships, after.relationships, { it.id }) { Txt.diagramDiff.relationships }
            compare(before.notes, after.notes, { it.id }) { Txt.diagramDiff.notes }
            compare(before.categories, after.categories, { it.id }) { Txt.diagramDiff.categories }
            compare(before.noteConnections, after.noteConnections, { it.id }) { Txt.diagramDiff.noteConnections }
            compare(before.sqlBlocks, after.sqlBlocks, { it.id }) { Txt.diagramDiff.sqlBlocks }
            // the order alone: moved blocks
            if (before.sqlBlocks != after.sqlBlocks && before.sqlBlocks.toSet() == after.sqlBlocks.toSet()) parts += Translated.of { Txt.diagramDiff.sqlBlocksOrder }
            if (before.defaultSchema != after.defaultSchema) parts += Translated.of { Txt.diagramDiff.defaultSchema }
            if (before.extensions != after.extensions) parts += Translated.of { Txt.diagramDiff.extensions }
            if (before.exportOptions != after.exportOptions) parts += Translated.of { Txt.diagramDiff.exportOptions }
            return DiagramDiff(added, changed, removed, parts)
        }
    }
}
