package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.tr

/** Full-text search over names, comments and texts of a diagram (case-insensitive substring). */
object DiagramSearch {

    /**
     * A hit. [elementId] is what gets selected (table, note, relationship); [columnId] is set for hits in a column,
     * which the properties panel then expands.
     */
    data class Match(val elementId: String, val label: String, val columnId: String? = null)

    /** Hits in diagram order: each table with its columns, indexes and constraints, then notes and relationships. */
    fun find(d: Diagram, query: String): List<Match> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        fun String?.hit() = this != null && contains(q, ignoreCase = true)
        val matches = mutableListOf<Match>()
        d.tables.forEach { t ->
            val kind = if (t.isView) "View" else tr("Tabelle", "Table")
            val qualified = listOfNotNull(t.schema, t.name).joinToString(".")
            when {
                t.name.hit() || t.schema.hit() -> matches += Match(t.id, "$kind $qualified")
                t.comment.hit() -> matches += Match(t.id, tr("$kind $qualified (Kommentar)", "$kind $qualified (comment)"))
                t.view?.sql.hit() -> matches += Match(t.id, tr("View $qualified (Abfrage)", "View $qualified (query)"))
            }
            t.columns.forEach { c ->
                when {
                    c.name.hit() -> matches += Match(t.id, tr("Spalte ${t.name}.${c.name}", "Column ${t.name}.${c.name}"), c.id)
                    c.comment.hit() -> matches += Match(t.id, tr("Spalte ${t.name}.${c.name} (Kommentar)", "Column ${t.name}.${c.name} (comment)"), c.id)
                }
            }
            t.indexes.filter { it.name.hit() || it.comment.hit() }.forEach { matches += Match(t.id, tr("Index ${it.name} (${t.name})", "Index ${it.name} (${t.name})")) }
            t.uniqueConstraints.filter { it.name.hit() }.forEach { matches += Match(t.id, tr("Unique ${it.name} (${t.name})", "Unique ${it.name} (${t.name})")) }
            t.checkConstraints.filter { it.name.hit() || it.expression.hit() }.forEach {
                matches += Match(t.id, tr("Check ${it.name ?: it.expression} (${t.name})", "Check ${it.name ?: it.expression} (${t.name})"))
            }
        }
        d.notes.filter { it.text.hit() }.forEach { n ->
            val first = n.text.lineSequence().first().let { if (it.length > 40) it.take(39) + "…" else it }
            matches += Match(n.id, tr("Notiz „$first“", "Note “$first”"))
        }
        d.relationships.filter { it.name.hit() }.forEach { r -> matches += Match(r.id, tr("Beziehung ${r.name}", "Relationship ${r.name}")) }
        return matches
    }
}
