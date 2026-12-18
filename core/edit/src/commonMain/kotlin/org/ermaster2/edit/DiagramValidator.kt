package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.tr

/**
 * Checks the references and names of a diagram that did not come from the editor's own edit steps
 * (a file written by hand or by an AI) and repairs what can be repaired unambiguously.
 *
 * [check] reports, [repair] returns the repaired diagram together with what it changed. Dangling references are
 * removed; duplicate IDs and names cannot be repaired without guessing and are only reported.
 */
object DiagramValidator {

    /** A finding; it keeps both languages, so that a message shown for a while follows a language switch. */
    data class Problem(val de: String, val en: String, val repairable: Boolean) {
        val message: String get() = tr(de, en)
    }

    data class Result(val diagram: Diagram, val problems: List<Problem>) {
        val repaired: List<Problem> get() = problems.filter { it.repairable }
        val remaining: List<Problem> get() = problems.filterNot { it.repairable }
    }

    fun check(d: Diagram): List<Problem> = repair(d).problems

    fun repair(d: Diagram): Result {
        val problems = mutableListOf<Problem>()
        fun fixed(de: String, en: String) { problems += Problem(de, en, repairable = true) }
        fun reported(de: String, en: String) { problems += Problem(de, en, repairable = false) }

        // ---- IDs and names that cannot be repaired without guessing
        val elementIds = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id } +
            d.categories.map { it.id } + d.noteConnections.map { it.id }
        elementIds.duplicates().forEach { reported("ID „$it“ kommt mehrfach vor", "ID “$it” occurs more than once") }
        d.tables.groupBy { (it.schema.orEmpty() + "." + it.name).lowercase() }.values.filter { it.size > 1 }.forEach {
            reported("Name „${it.first().name}“ kommt mehrfach vor", "Name “${it.first().name}” occurs more than once")
        }
        for (t in d.tables) {
            if (t.name.isBlank()) reported("Tabelle ${t.id} hat keinen Namen", "Table ${t.id} has no name")
            t.columns.map { it.id }.duplicates().forEach {
                reported("Tabelle ${t.name}: Spalten-ID „$it“ kommt mehrfach vor", "Table ${t.name}: column ID “$it” occurs more than once")
            }
            t.columns.groupBy { it.name.lowercase() }.values.filter { it.size > 1 }.forEach {
                reported("Tabelle ${t.name}: Spalte „${it.first().name}“ kommt mehrfach vor", "Table ${t.name}: column “${it.first().name}” occurs more than once")
            }
            t.columns.filter { it.name.isBlank() }.forEach {
                reported("Tabelle ${t.name}: Spalte ${it.id} hat keinen Namen", "Table ${t.name}: column ${it.id} has no name")
            }
        }

        // ---- references inside tables
        val tables = d.tables.map { t ->
            val columnIds = t.columns.map { it.id }.toSet()
            // empty indexes, constraints and relationships are drafts (the editor creates them so) and stay
            val indexes = t.indexes.map { i ->
                val elements = i.columns.filter { it.columnId == null || it.columnId in columnIds }
                val include = i.includeColumnIds.filter { it in columnIds }
                if (elements.size != i.columns.size || include.size != i.includeColumnIds.size) {
                    fixed("Tabelle ${t.name}, Index ${i.name}: Verweis auf fehlende Spalte entfernt", "Table ${t.name}, index ${i.name}: reference to a missing column removed")
                }
                i.copy(columns = elements, includeColumnIds = include)
            }
            val uniques = t.uniqueConstraints.map { u ->
                val cols = u.columnIds.filter { it in columnIds }
                val label = u.name ?: u.id
                if (cols.size != u.columnIds.size) {
                    fixed("Tabelle ${t.name}, Unique-Constraint $label: Verweis auf fehlende Spalte entfernt", "Table ${t.name}, unique constraint $label: reference to a missing column removed")
                }
                u.copy(columnIds = cols)
            }
            // a view has no keys or constraints
            if (t.isView && (t.columns.any { it.primaryKey || it.notNull || it.unique } || t.indexes.isNotEmpty() || t.uniqueConstraints.isNotEmpty())) {
                fixed("View ${t.name}: Schlüssel und Constraints entfernt", "View ${t.name}: keys and constraints removed")
                t.copy(
                    columns = t.columns.map { it.copy(primaryKey = false, notNull = false, unique = false) },
                    indexes = emptyList(), uniqueConstraints = emptyList(), checkConstraints = emptyList(),
                )
            } else if (indexes != t.indexes || uniques != t.uniqueConstraints) t.copy(indexes = indexes, uniqueConstraints = uniques) else t
        }
        val byId = tables.associateBy { it.id }
        val noteIds = d.notes.map { it.id }.toSet()

        // ---- relationships
        val relationships = d.relationships.mapNotNull { r ->
            val parent = byId[r.parentTableId]
            val child = byId[r.childTableId]
            val label = r.name ?: r.id
            when {
                parent == null || child == null -> {
                    fixed("Beziehung $label: Tabelle fehlt, Beziehung entfernt", "Relationship $label: table missing, relationship removed")
                    null
                }
                parent.isView || child.isView -> {
                    fixed("Beziehung $label mit einer View entfernt", "Relationship $label with a view removed")
                    null
                }
                else -> {
                    val pairs = r.columns.filter { child.column(it.childColumnId) != null && parent.column(it.parentColumnId) != null }
                    if (pairs.size != r.columns.size) {
                        fixed("Beziehung $label: Verweis auf fehlende Spalte entfernt", "Relationship $label: reference to a missing column removed")
                    }
                    r.copy(columns = pairs)
                }
            }
        }

        // ---- categories and note connections
        val nodeIds = byId.keys + noteIds
        val categories = d.categories.map { c ->
            val members = c.nodeIds.filter { it in nodeIds }.distinct()
            if (members.size != c.nodeIds.size) {
                fixed("Kategorie ${c.name}: Verweis auf fehlendes Element entfernt", "Category ${c.name}: reference to a missing element removed")
                c.copy(nodeIds = members)
            } else c
        }
        val noteConnections = d.noteConnections.filter { nc ->
            (nc.noteId in noteIds && nc.targetId in nodeIds && nc.noteId != nc.targetId).also {
                if (!it) fixed("Notiz-Verbindung ${nc.id}: Element fehlt, entfernt", "Note connection ${nc.id}: element missing, removed")
            }
        }

        val repaired = d.copy(tables = tables, relationships = relationships, categories = categories, noteConnections = noteConnections)
        return Result(if (repaired == d) d else repaired, problems)
    }

    private fun List<String>.duplicates(): Set<String> = groupingBy { it }.eachCount().filter { it.value > 1 }.keys
}
