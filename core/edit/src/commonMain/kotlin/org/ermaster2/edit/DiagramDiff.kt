package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.tr

/** What changed between two states of a diagram, by element ID (tables and views, notes, relationships, categories, note connections). */
data class DiagramDiff(
    val added: Set<String>,
    val changed: Set<String>,
    val removed: Set<String>,
    /** Short description, e.g. "+2 Tabellen, 1 Tabelle geändert, −1 Beziehung". */
    val summary: String,
) {
    /** Elements to highlight in the new state. */
    val highlighted: Set<String> get() = added + changed
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty()

    companion object {
        fun of(before: Diagram, after: Diagram): DiagramDiff {
            val added = mutableSetOf<String>()
            val changed = mutableSetOf<String>()
            val removed = mutableSetOf<String>()
            val parts = mutableListOf<String>()

            fun <T> compare(old: List<T>, new: List<T>, id: (T) -> String, de: Triple<String, String, String>, en: Triple<String, String, String>) {
                val o = old.associateBy(id)
                val n = new.associateBy(id)
                val a = n.keys - o.keys
                val r = o.keys - n.keys
                val c = n.keys.intersect(o.keys).filter { o[it] != n[it] }
                added += a; removed += r; changed += c
                if (a.isNotEmpty()) parts += "+${a.size} " + tr(de.first, en.first)
                if (c.isNotEmpty()) parts += "${c.size} " + tr(de.second, en.second)
                if (r.isNotEmpty()) parts += "−${r.size} " + tr(de.third, en.third)
            }
            compare(before.tables, after.tables, { it.id }, Triple("Tabelle(n)", "Tabelle(n) geändert", "Tabelle(n)"), Triple("table(s)", "table(s) changed", "table(s)"))
            compare(before.relationships, after.relationships, { it.id }, Triple("Beziehung(en)", "Beziehung(en) geändert", "Beziehung(en)"), Triple("relationship(s)", "relationship(s) changed", "relationship(s)"))
            compare(before.notes, after.notes, { it.id }, Triple("Notiz(en)", "Notiz(en) geändert", "Notiz(en)"), Triple("note(s)", "note(s) changed", "note(s)"))
            compare(before.categories, after.categories, { it.id }, Triple("Kategorie(n)", "Kategorie(n) geändert", "Kategorie(n)"), Triple("category(-ies)", "category(-ies) changed", "category(-ies)"))
            compare(before.noteConnections, after.noteConnections, { it.id }, Triple("Notiz-Verbindung(en)", "Notiz-Verbindung(en) geändert", "Notiz-Verbindung(en)"), Triple("note connection(s)", "note connection(s) changed", "note connection(s)"))
            return DiagramDiff(added, changed, removed, parts.joinToString(", ").ifEmpty { tr("keine Änderungen", "no changes") })
        }
    }
}
