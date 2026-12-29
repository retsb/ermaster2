package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.Txt

/** Full-text search over names, comments and texts of a diagram (case-insensitive substring). */
object DiagramSearch {

    /**
     * A hit. [elementId] is what gets selected (table, note, relationship); [columnId] is set for hits in a column,
     * which the properties panel then expands.
     */
    data class Match(val elementId: String, val label: String, val columnId: String? = null)

    /** Hits in diagram order: each table with its columns, indexes and constraints, then notes, own SQL and relationships. */
    fun find(d: Diagram, query: String): List<Match> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        fun String?.hit() = this != null && contains(q, ignoreCase = true)
        val matches = mutableListOf<Match>()
        d.tables.forEach { t ->
            val kind = if (t.isView) Txt.common.view else Txt.common.table
            val qualified = d.displayName(t)
            when {
                t.name.hit() || t.schema.hit() -> matches += Match(t.id, "$kind $qualified")
                t.comment.hit() -> matches += Match(t.id, Txt.diagramSearch.comment(kind = kind, qualified = qualified))
                t.view?.sql.hit() -> matches += Match(t.id, Txt.diagramSearch.viewQuery(qualified = qualified))
            }
            t.columns.forEach { c ->
                when {
                    c.name.hit() -> matches += Match(t.id, Txt.common.columnNamed(table = t.name, column = c.name), c.id)
                    c.comment.hit() -> matches += Match(t.id, Txt.diagramSearch.columnComment(table = t.name, column = c.name), c.id)
                }
            }
            t.indexes.filter { it.name.hit() || it.comment.hit() }.forEach { matches += Match(t.id, Txt.diagramSearch.index(name = it.name, table = t.name)) }
            t.uniqueConstraints.filter { it.name.hit() }.forEach { matches += Match(t.id, Txt.diagramSearch.unique(name = it.name, table = t.name)) }
            t.checkConstraints.filter { it.name.hit() || it.expression.hit() }.forEach {
                matches += Match(t.id, Txt.diagramSearch.check(name = it.name ?: it.expression, table = t.name))
            }
        }
        d.tables.forEach { t ->
            t.rowSecurity.policies.filter { it.name.hit() || it.using.hit() || it.check.hit() || it.comment.hit() || it.roles.any { r -> r.hit() } }.forEach {
                matches += Match(t.id, Txt.common.policyOfTable(name = it.name, table = t.name))
            }
        }
        d.notes.filter { it.text.hit() }.forEach { n ->
            val first = n.text.lineSequence().first().let { if (it.length > 40) it.take(39) + "…" else it }
            matches += Match(n.id, Txt.diagramSearch.note(text = first))
        }
        d.sqlBlocks.forEach { b ->
            if (b.name.hit()) matches += Match(b.id, Txt.diagramSearch.ownSql(name = b.name))
            else if (b.sql.hit()) matches += Match(b.id, Txt.diagramSearch.ownSqlText(name = b.name))
        }
        d.relationships.filter { it.name.hit() }.forEach { r -> matches += Match(r.id, Txt.diagramSearch.relationship(table = r.name)) }
        return matches
    }
}
