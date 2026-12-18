package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.tr

/** What changed between two states of a diagram, by element ID (tables and views, notes, relationships, categories, note connections). */
data class DiagramDiff(
    val added: Set<String>,
    val changed: Set<String>,
    val removed: Set<String>,
    /** Parts of the summary as German/English pairs, so that it follows the UI language. */
    private val parts: List<Pair<String, String>>,
) {
    /** Short description in the current language, e.g. "+2 Tabelle(n), 1 Tabelle(n) geändert, −1 Beziehung(en)". */
    val summary: String get() = parts.joinToString(", ") { (de, en) -> tr(de, en) }.ifEmpty { tr("keine Änderungen", "no changes") }

    /** Elements to highlight in the new state. */
    val highlighted: Set<String> get() = added + changed
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty()

    companion object {
        fun of(before: Diagram, after: Diagram): DiagramDiff {
            val added = mutableSetOf<String>()
            val changed = mutableSetOf<String>()
            val removed = mutableSetOf<String>()
            val parts = mutableListOf<Pair<String, String>>()

            fun <T> compare(old: List<T>, new: List<T>, id: (T) -> String, de: Triple<String, String, String>, en: Triple<String, String, String>) {
                val o = old.associateBy(id)
                val n = new.associateBy(id)
                val a = n.keys - o.keys
                val r = o.keys - n.keys
                val c = n.keys.intersect(o.keys).filter { o[it] != n[it] }
                added += a; removed += r; changed += c
                if (a.isNotEmpty()) parts += "+${a.size} ${de.first}" to "+${a.size} ${en.first}"
                if (c.isNotEmpty()) parts += "${c.size} ${de.second}" to "${c.size} ${en.second}"
                if (r.isNotEmpty()) parts += "−${r.size} ${de.third}" to "−${r.size} ${en.third}"
            }
            compare(before.tables, after.tables, { it.id }, Triple("Tabelle(n)", "Tabelle(n) geändert", "Tabelle(n)"), Triple("table(s)", "table(s) changed", "table(s)"))
            compare(before.relationships, after.relationships, { it.id }, Triple("Beziehung(en)", "Beziehung(en) geändert", "Beziehung(en)"), Triple("relationship(s)", "relationship(s) changed", "relationship(s)"))
            compare(before.notes, after.notes, { it.id }, Triple("Notiz(en)", "Notiz(en) geändert", "Notiz(en)"), Triple("note(s)", "note(s) changed", "note(s)"))
            compare(before.categories, after.categories, { it.id }, Triple("Kategorie(n)", "Kategorie(n) geändert", "Kategorie(n)"), Triple("category(-ies)", "category(-ies) changed", "category(-ies)"))
            compare(before.noteConnections, after.noteConnections, { it.id }, Triple("Notiz-Verbindung(en)", "Notiz-Verbindung(en) geändert", "Notiz-Verbindung(en)"), Triple("note connection(s)", "note connection(s) changed", "note connection(s)"))
            return DiagramDiff(added, changed, removed, parts)
        }
    }
}
