package org.ermaster2.edit

import org.ermaster2.model.Diagram
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Translated
import org.ermaster2.model.Txt

/**
 * Checks the references and names of a diagram that did not come from the editor's own edit steps
 * (a file written by hand or by an AI) and repairs what can be repaired unambiguously.
 *
 * [check] reports, [repair] returns the repaired diagram together with what it changed. Dangling references are
 * removed; duplicate IDs and names cannot be repaired without guessing and are only reported.
 */
object DiagramValidator {

    /** A finding; it keeps every language, so that a message shown for a while follows a language switch. */
    data class Problem(val text: Translated, val repairable: Boolean) {
        val message: String get() = text.text
    }

    data class Result(val diagram: Diagram, val problems: List<Problem>) {
        val repaired: List<Problem> get() = problems.filter { it.repairable }
        val remaining: List<Problem> get() = problems.filterNot { it.repairable }
    }

    fun check(d: Diagram): List<Problem> = repair(d).problems

    fun repair(d: Diagram): Result {
        val problems = mutableListOf<Problem>()
        fun fixed(text: () -> String) { problems += Problem(Translated.of(text), repairable = true) }
        fun reported(text: () -> String) { problems += Problem(Translated.of(text), repairable = false) }

        // ---- IDs and names that cannot be repaired without guessing
        val elementIds = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id } +
            d.categories.map { it.id } + d.noteConnections.map { it.id } + d.sqlBlocks.map { it.id }
        elementIds.duplicates().forEach { reported { Txt.diagramValidator.idOccursMoreThanOnce(id = it) } }
        d.tables.groupBy { (d.schemaOf(it).orEmpty() + "." + it.name).lowercase() }.values.filter { it.size > 1 }.forEach {
            reported { Txt.diagramValidator.nameOccursMoreThanOnce(firstName = it.first().name) }
        }
        for (t in d.tables) {
            if (t.name.isBlank()) reported { Txt.diagramValidator.tableHasNoName(id = t.id) }
            t.columns.map { it.id }.duplicates().forEach {
                reported { Txt.diagramValidator.tableColumnIdOccursMore(table = t.name, id = it) }
            }
            t.columns.groupBy { it.name.lowercase() }.values.filter { it.size > 1 }.forEach {
                reported { Txt.diagramValidator.tableColumnOccursMoreThan(table = t.name, firstName = it.first().name) }
            }
            t.columns.filter { it.name.isBlank() }.forEach {
                reported { Txt.diagramValidator.tableColumnHasNoName(table = t.name, id = it.id) }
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
                    fixed { Txt.diagramValidator.tableIndexReferenceMissingColumn(table = t.name, index = i.name) }
                }
                i.copy(columns = elements, includeColumnIds = include)
            }
            val uniques = t.uniqueConstraints.map { u ->
                val cols = u.columnIds.filter { it in columnIds }
                val label = u.name ?: u.id
                if (cols.size != u.columnIds.size) {
                    fixed { Txt.diagramValidator.tableUniqueConstraintReferenceMissing(table = t.name, label = label) }
                }
                u.copy(columnIds = cols)
            }
            // a view has no keys or constraints
            if (t.isView && (t.columns.any { it.primaryKey || it.notNull || it.unique } || t.indexes.isNotEmpty() || t.uniqueConstraints.isNotEmpty() || t.rowSecurity != RowSecurity())) {
                fixed { Txt.diagramValidator.viewKeysConstraintsRemoved(table = t.name) }
                t.copy(
                    columns = t.columns.map { it.copy(primaryKey = false, notNull = false, unique = false) },
                    indexes = emptyList(), uniqueConstraints = emptyList(), checkConstraints = emptyList(), rowSecurity = RowSecurity(),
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
                    fixed { Txt.diagramValidator.relationshipTableMissingRelationshipRemoved(label = label) }
                    null
                }
                parent.isView || child.isView -> {
                    fixed { Txt.diagramValidator.relationshipViewRemoved(label = label) }
                    null
                }
                else -> {
                    val pairs = r.columns.filter { child.column(it.childColumnId) != null && parent.column(it.parentColumnId) != null }
                    if (pairs.size != r.columns.size) {
                        fixed { Txt.diagramValidator.relationshipReferenceMissingColumnRemoved(label = label) }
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
                fixed { Txt.diagramValidator.categoryReferenceMissingElementRemoved(column = c.name) }
                c.copy(nodeIds = members)
            } else c
        }
        val noteConnections = d.noteConnections.filter { nc ->
            (nc.noteId in noteIds && nc.targetId in nodeIds && nc.noteId != nc.targetId).also {
                if (!it) fixed { Txt.diagramValidator.noteConnectionElementMissingRemoved(id = nc.id) }
            }
        }

        val repaired = d.copy(tables = tables, relationships = relationships, categories = categories, noteConnections = noteConnections)
        return Result(if (repaired == d) d else repaired, problems)
    }

    private fun List<String>.duplicates(): Set<String> = groupingBy { it }.eachCount().filter { it.value > 1 }.keys
}
