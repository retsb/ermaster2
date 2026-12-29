package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Diagram
import org.ermaster2.model.Txt

/**
 * Categories: named partial views of the diagram (tabs below the canvas), drawn as areas in the overall view.
 * Membership is explicit ([Category.nodeIds]); deleting a category keeps its tables and notes.
 */
object CategoryEdits {

    /**
     * New category "Kategorie n" with the given members. With members, the area follows them
     * (no stored bounds); an empty category keeps [area] so that it stays visible.
     */
    fun add(d: Diagram, nodeIds: List<String>, area: Bounds): Pair<Diagram, String> {
        val taken = d.categories.map { it.name.lowercase() }.toSet()
        val name = generateSequence(1) { it + 1 }.map { Txt.categoryEdits.category(number = it) }.first { it.lowercase() !in taken }
        val existing = (d.tables.map { it.id } + d.notes.map { it.id }).toSet()
        val members = nodeIds.filter { it in existing }.distinct()
        val category = Category(DiagramEdits.newId("g"), name, members, bounds = if (members.isEmpty()) area else null)
        return d.copy(categories = d.categories + category) to category.id
    }

    fun update(d: Diagram, categoryId: String, change: (Category) -> Category): Diagram =
        d.copy(categories = d.categories.map { if (it.id == categoryId) change(it) else it })

    /** Adds [nodeIds] to the category or removes them. */
    fun setMembership(d: Diagram, categoryId: String, nodeIds: Collection<String>, member: Boolean): Diagram = update(d, categoryId) { c ->
        c.copy(nodeIds = if (member) (c.nodeIds + nodeIds).distinct() else c.nodeIds.filter { it !in nodeIds })
    }

    /** Moves the category with its members (and a stored area). */
    fun move(d: Diagram, categoryId: String, dx: Int, dy: Int): Diagram {
        val c = d.categories.firstOrNull { it.id == categoryId } ?: return d
        if (dx == 0 && dy == 0) return d
        val moved = DiagramEdits.moveNodes(d, c.nodeIds.toSet(), dx, dy)
        return update(moved, categoryId) { it.copy(bounds = it.bounds?.let { b -> b.copy(x = b.x + dx, y = b.y + dy) }) }
    }

    /**
     * The part of the diagram a category tab shows: its tables and notes, the note connections between them,
     * no category areas. Relationships are kept for every member child table, so that FK columns stay marked
     * as such; the layout draws only lines whose two tables are visible. `null` = the whole diagram.
     */
    fun view(d: Diagram, categoryId: String?): Diagram {
        val c = d.categories.firstOrNull { it.id == categoryId } ?: return d
        val ids = c.nodeIds.toSet()
        return Diagram(
            tables = d.tables.filter { it.id in ids },
            notes = d.notes.filter { it.id in ids },
            relationships = d.relationships.filter { it.childTableId in ids },
            noteConnections = d.noteConnections.filter { it.noteId in ids && it.targetId in ids },
            database = d.database,
            defaultSchema = d.defaultSchema,
            exportOptions = d.exportOptions,
            extensions = d.extensions,
            sqlBlocks = d.sqlBlocks,
        )
    }
}
