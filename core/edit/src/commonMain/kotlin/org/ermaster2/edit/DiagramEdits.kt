package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Anchor
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Point
import org.ermaster2.model.Policy
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Editing steps as pure functions: diagram in, new diagram out.
 * Dependent elements (FK pairs, indexes, unique constraints, categories) are kept consistent
 * so that the model never refers to anything deleted.
 */
object DiagramEdits {

    @OptIn(ExperimentalUuidApi::class)
    fun newId(prefix: String): String = prefix + Uuid.random().toHexString().take(12)

    // ------------------------------------------------------------ Tables and notes

    /** Names given automatically to new elements (`table1`, `column2`, `view1`, `Kategorie 1` …), meant to be replaced. */
    fun isGeneratedName(name: String): Boolean = GENERATED_NAME.matches(name)

    private val GENERATED_NAME = Regex("""(table|view|column|Kategorie |Category |SQL )\d+""")

    /** New table with the primary key column of the database's template (`id bigint` identity in PostgreSQL) at the position; returns diagram and ID. */
    fun addTable(d: Diagram, x: Int, y: Int): Pair<Diagram, String> {
        val name = uniqueName("table", d.tables.map { it.name })
        val pk = DialectConfig.of(d.database).newTable.primaryKey
        val table = Table(
            id = newId("t"), name = name, bounds = Bounds(x, y),
            columns = listOf(Column(newId("c"), pk.name, pk.type, notNull = true, primaryKey = true, identity = pk.keyGeneration)),
        )
        return d.copy(tables = d.tables + table) to table.id
    }

    /** New empty view `view1`, `view2` …; names are unique across tables and views (shared namespace). */
    fun addView(d: Diagram, x: Int, y: Int): Pair<Diagram, String> {
        val name = uniqueName("view", d.tables.map { it.name })
        val view = Table(id = newId("t"), name = name, bounds = Bounds(x, y), view = ViewDefinition())
        return d.copy(tables = d.tables + view) to view.id
    }

    fun addNote(d: Diagram, x: Int, y: Int, text: String = Txt.common.note): Pair<Diagram, String> {
        val note = Note(newId("n"), text, Bounds(x, y))
        return d.copy(notes = d.notes + note) to note.id
    }

    fun updateTable(d: Diagram, tableId: String, change: (Table) -> Table): Diagram =
        d.copy(tables = d.tables.map { if (it.id == tableId) change(it) else it })

    fun updateNote(d: Diagram, noteId: String, change: (Note) -> Note): Diagram =
        d.copy(notes = d.notes.map { if (it.id == noteId) change(it) else it })

    fun updateRelationship(d: Diagram, relationshipId: String, change: (Relationship) -> Relationship): Diagram =
        d.copy(relationships = d.relationships.map { if (it.id == relationshipId) change(it) else it })

    /** Moves tables and notes; bendpoints move along when both ends of the line move. */
    fun moveNodes(d: Diagram, ids: Set<String>, dx: Int, dy: Int): Diagram {
        if (ids.isEmpty() || (dx == 0 && dy == 0)) return d
        fun Bounds.moved() = copy(x = x + dx, y = y + dy)
        return d.copy(
            tables = d.tables.map { if (it.id in ids) it.copy(bounds = it.bounds.moved()) else it },
            notes = d.notes.map { if (it.id in ids) it.copy(bounds = it.bounds.moved()) else it },
            relationships = d.relationships.map { r ->
                if (r.bendpoints.isNotEmpty() && r.parentTableId in ids && r.childTableId in ids)
                    r.copy(bendpoints = r.bendpoints.map { Point(it.x + dx, it.y + dy) })
                else r
            },
        )
    }

    /** Schema of the tables and views in [ids]; blank = the diagram's default one. */
    fun setSchema(d: Diagram, ids: Set<String>, schema: String?): Diagram =
        d.copy(tables = d.tables.map { if (it.id in ids) it.copy(schema = schema?.ifBlank { null }) else it })

    /** Color for tables (header), notes and categories; `null` = default color. */
    fun setColor(d: Diagram, ids: Set<String>, color: Rgb?): Diagram = d.copy(
        tables = d.tables.map { if (it.id in ids) it.copy(color = color) else it },
        notes = d.notes.map { if (it.id in ids) it.copy(color = color) else it },
        categories = d.categories.map { if (it.id in ids) it.copy(color = color) else it },
    )

    /** Back to the natural size: tables, views and notes in [ids] lose their stored width and height. */
    fun fitToContent(d: Diagram, ids: Set<String>): Diagram = d.copy(
        tables = d.tables.map { if (it.id in ids) it.copy(bounds = it.bounds.copy(width = null, height = null)) else it },
        notes = d.notes.map { if (it.id in ids) it.copy(bounds = it.bounds.copy(width = null, height = null)) else it },
    )

    /**
     * Resize: tables only change width (the height follows from the columns),
     * notes change width and height. Values below [minSize] are raised.
     */
    fun resize(d: Diagram, id: String, width: Int, height: Int, minSize: Int = 40): Diagram {
        val w = maxOf(width, minSize)
        val h = maxOf(height, minSize)
        return d.copy(
            tables = d.tables.map { if (it.id == id) it.copy(bounds = it.bounds.copy(width = w)) else it },
            notes = d.notes.map { if (it.id == id) it.copy(bounds = it.bounds.copy(width = w, height = h)) else it },
        )
    }

    /**
     * Connects a note with a table or another note; [fromId] and [toId] may come in either order,
     * but at least one of them must be a note. Returns `null` for anything else, for an element with
     * itself and for a connection that exists already (in either direction).
     */
    fun addNoteConnection(d: Diagram, fromId: String, toId: String): Pair<Diagram, String>? {
        if (fromId == toId) return null
        val noteIds = d.notes.map { it.id }.toSet()
        val nodeIds = noteIds + d.tables.map { it.id }
        if (fromId !in nodeIds || toId !in nodeIds) return null
        val (noteId, targetId) = when {
            fromId in noteIds -> fromId to toId
            toId in noteIds -> toId to fromId
            else -> return null
        }
        if (d.noteConnections.any { setOf(it.noteId, it.targetId) == setOf(noteId, targetId) }) return null
        val connection = NoteConnection(newId("nc"), noteId, targetId)
        return d.copy(noteConnections = d.noteConnections + connection) to connection.id
    }

    /**
     * Deletes tables, notes, relationships, note connections, own SQL blocks and categories (a category's members stay). Relationships of deleted tables are removed as well;
     * their FK columns in remaining tables are removed as in [deleteRelationship]. Note connections go along with their ends.
     */
    fun delete(d: Diagram, ids: Set<String>): Diagram {
        val (deleted, kept) = d.relationships.partition { it.id in ids || it.parentTableId in ids || it.childTableId in ids }
        val start = d.copy(tables = d.tables.filter { it.id !in ids }, relationships = kept)
        val owned = deleted.filter { it.ownsColumns && it.childTableId !in ids }.groupBy({ it.childTableId }, { r -> r.columns.map { it.childColumnId } })
        var result = start
        do {
            // deleting a column also ends the use of others by relationships that refer to it
            val remaining = result.relationships
            val stillUsed = remaining.groupBy({ it.childTableId }, { r -> r.columns.map { it.childColumnId } }).mapValues { it.value.flatten().toSet() }
            result = deleteColumns(start, owned.mapValues { (child, columns) -> columns.flatten().toSet() - stillUsed[child].orEmpty() })
        } while (result.relationships.sumOf { it.columns.size } < remaining.sumOf { it.columns.size })
        result = result.copy(
            notes = result.notes.filter { it.id !in ids },
            sqlBlocks = result.sqlBlocks.filter { it.id !in ids },
            categories = result.categories.filter { it.id !in ids }.map { c -> c.copy(nodeIds = c.nodeIds.filter { it !in ids }) },
            noteConnections = result.noteConnections.filter { it.id !in ids && it.noteId !in ids && it.targetId !in ids },
        )
        return result
    }

    // ------------------------------------------------------------ Columns

    /** New column after [afterColumnId] (or at the end); returns diagram and ID. */
    fun addColumn(d: Diagram, tableId: String, afterColumnId: String? = null): Pair<Diagram, String> {
        val id = newId("c")
        val result = updateTable(d, tableId) { t ->
            val column = Column(id, uniqueName("column", t.columns.map { it.name }), DialectConfig.of(d.database).types.newColumn)
            val at = t.columns.indexOfFirst { it.id == afterColumnId }.let { if (it < 0) t.columns.size else it + 1 }
            t.copy(columns = t.columns.take(at) + column + t.columns.drop(at))
        }
        return result to id
    }

    fun updateColumn(d: Diagram, tableId: String, columnId: String, change: (Column) -> Column): Diagram =
        updateTable(d, tableId) { t -> t.copy(columns = t.columns.map { if (it.id == columnId) change(it) else it }) }

    /** Moves a column by [delta] positions within the table. */
    fun moveColumn(d: Diagram, tableId: String, columnId: String, delta: Int): Diagram = updateTable(d, tableId) { t ->
        val from = t.columns.indexOfFirst { it.id == columnId }
        val to = (from + delta).coerceIn(0, t.columns.lastIndex)
        if (from < 0 || from == to) t
        else t.copy(columns = t.columns.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Deletes columns and cleans up indexes, unique constraints and foreign key pairs. */
    fun deleteColumns(d: Diagram, tableId: String, columnIds: Set<String>): Diagram = deleteColumns(d, mapOf(tableId to columnIds))

    /** [columns]: the IDs of the columns to delete for each table ID. */
    private fun deleteColumns(d: Diagram, columns: Map<String, Set<String>>): Diagram {
        if (columns.values.all { it.isEmpty() }) return d
        val tables = d.tables.map { t ->
            val columnIds = columns[t.id].orEmpty()
            if (columnIds.isEmpty()) t
            else t.copy(
                columns = t.columns.filter { it.id !in columnIds },
                indexes = t.indexes.map { i ->
                    i.copy(
                        columns = i.columns.filter { it.columnId == null || it.columnId !in columnIds },
                        includeColumnIds = i.includeColumnIds.filter { it !in columnIds },
                    )
                }.filter { it.columns.isNotEmpty() },
                uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(columnIds = u.columnIds.filter { it !in columnIds }) }
                    .filter { it.columnIds.isNotEmpty() },
            )
        }
        val relationships = d.relationships.map { r ->
            r.copy(columns = r.columns.filterNot {
                it.childColumnId in columns[r.childTableId].orEmpty() || it.parentColumnId in columns[r.parentTableId].orEmpty()
            })
        }.filter { it.columns.isNotEmpty() }
        return d.copy(tables = tables, relationships = relationships)
    }

    // ------------------------------------------------------------ Indexes and constraints

    /** New index on the given columns; name [baseName] (default `<table>_idx`), made unique within the diagram. */
    fun addIndex(d: Diagram, tableId: String, columnIds: List<String> = emptyList(), baseName: String? = null): Pair<Diagram, String> {
        val table = d.table(tableId) ?: return d to ""
        val name = uniqueName(baseName ?: "${table.name}_idx", d.tables.flatMap { t -> t.indexes.map { it.name } }, firstPlain = true)
        val index = Index(newId("i"), name, columns = columnIds.map { IndexColumn(it) })
        return updateTable(d, tableId) { it.copy(indexes = it.indexes + index) } to index.id
    }

    fun updateIndex(d: Diagram, tableId: String, indexId: String, change: (Index) -> Index): Diagram =
        updateTable(d, tableId) { t -> t.copy(indexes = t.indexes.map { if (it.id == indexId) change(it) else it }) }

    fun addUniqueConstraint(d: Diagram, tableId: String, columnIds: List<String> = emptyList()): Pair<Diagram, String> {
        val u = UniqueConstraint(newId("u"), columnIds = columnIds)
        return updateTable(d, tableId) { it.copy(uniqueConstraints = it.uniqueConstraints + u) } to u.id
    }

    fun updateUniqueConstraint(d: Diagram, tableId: String, id: String, change: (UniqueConstraint) -> UniqueConstraint): Diagram =
        updateTable(d, tableId) { t -> t.copy(uniqueConstraints = t.uniqueConstraints.map { if (it.id == id) change(it) else it }) }

    fun addCheckConstraint(d: Diagram, tableId: String, expression: String = ""): Pair<Diagram, String> {
        val c = CheckConstraint(newId("k"), expression = expression)
        return updateTable(d, tableId) { it.copy(checkConstraints = it.checkConstraints + c) } to c.id
    }

    fun updateCheckConstraint(d: Diagram, tableId: String, id: String, change: (CheckConstraint) -> CheckConstraint): Diagram =
        updateTable(d, tableId) { t -> t.copy(checkConstraints = t.checkConstraints.map { if (it.id == id) change(it) else it }) }

    /** Adds a policy; the first one of a table turns row-level security on, since it has no effect without. */
    fun addPolicy(d: Diagram, tableId: String): Pair<Diagram, String> {
        val id = newId("p")
        return updateTable(d, tableId) { t ->
            val names = t.rowSecurity.policies.map { it.name }.toSet()
            val name = generateSequence(1) { it + 1 }.map { "${t.name}_policy" + if (it == 1) "" else "_$it" }.first { it !in names }
            t.copy(rowSecurity = t.rowSecurity.copy(enabled = t.rowSecurity.enabled || names.isEmpty(), policies = t.rowSecurity.policies + Policy(id, name)))
        } to id
    }

    fun updatePolicy(d: Diagram, tableId: String, id: String, change: (Policy) -> Policy): Diagram =
        updateTable(d, tableId) { t -> t.copy(rowSecurity = t.rowSecurity.copy(policies = t.rowSecurity.policies.map { if (it.id == id) change(it) else it })) }

    /** Removes an index, unique or check constraint or policy of the table. */
    fun deleteTableItem(d: Diagram, tableId: String, itemId: String): Diagram = updateTable(d, tableId) { t ->
        t.copy(
            indexes = t.indexes.filter { it.id != itemId },
            uniqueConstraints = t.uniqueConstraints.filter { it.id != itemId },
            checkConstraints = t.checkConstraints.filter { it.id != itemId },
            rowSecurity = t.rowSecurity.copy(policies = t.rowSecurity.policies.filter { it.id != itemId }),
        )
    }

    /** Moves an element of a list by [delta] positions. */
    fun <T> List<T>.moved(index: Int, delta: Int): List<T> {
        val to = (index + delta).coerceIn(0, lastIndex)
        if (index !in indices || index == to) return this
        return toMutableList().apply { add(to, removeAt(index)) }
    }

    // ------------------------------------------------------------ Relationships

    /**
     * 1:N relationship as in ERMaster: for each primary key column of the parent table, an FK column
     * is created in the child table (name `<parent>_<column>`, `parent_<column>` for a self relationship, type without
     * serial/identity). If one of these names is taken, the relationship's role is numbered for all its columns:
     * `<parent>2_<column>`, `<parent>3_<column>` ….
     * Returns `null` if the parent table has no primary key or one of the two is a view.
     */
    fun addRelationship(d: Diagram, parentId: String, childId: String): Pair<Diagram, String>? {
        val parent = d.table(parentId) ?: return null
        val child = d.table(childId) ?: return null
        if (parent.primaryKey.isEmpty() || parent.isView || child.isView) return null
        val self = parentId == childId
        val taken = child.columns.map { it.name.lowercase() }.toSet()
        val role = if (self) "parent" else parent.name
        // one number per relationship, put after the role: parent_id, parent2_id, parent3_id …
        val prefix = (sequenceOf(role) + generateSequence(2) { it + 1 }.map { "$role$it" })
            .first { p -> parent.primaryKey.none { "${p}_${it.name}".lowercase() in taken } }
        val pairs = mutableListOf<ColumnPair>()
        val fkColumns = parent.primaryKey.map { pk ->
            Column(newId("c"), "${prefix}_${pk.name}", foreignKeyType(d, pk.type), notNull = !self).also { pairs += ColumnPair(it.id, pk.id) }
        }
        val relationship = Relationship(
            id = newId("r"), parentTableId = parentId, childTableId = childId, columns = pairs,
            parentCardinality = if (self) Cardinality.ZERO_OR_ONE else Cardinality.ONE,
        )
        val withColumns = updateTable(d, childId) { t ->
            val at = t.columns.indexOfLast { it.primaryKey } + 1
            t.copy(columns = t.columns.take(at) + fkColumns + t.columns.drop(at))
        }
        return withColumns.copy(relationships = withColumns.relationships + relationship) to relationship.id
    }

    /**
     * N:M relationship: a new junction table `<a>_<b>` at the position (in the schema of [aId]) gets a 1:N
     * relationship from each of the two tables. Its FK columns together form the primary key, so that each
     * pair occurs once, and both foreign keys delete along (ON DELETE CASCADE).
     * Works for a table with itself as well. Returns `null` if one of the tables has no primary key or is a view.
     */
    fun addManyToMany(d: Diagram, aId: String, bId: String, x: Int, y: Int): Pair<Diagram, String>? {
        val a = d.table(aId) ?: return null
        val b = d.table(bId) ?: return null
        if (a.primaryKey.isEmpty() || b.primaryKey.isEmpty() || a.isView || b.isView) return null
        val name = uniqueName("${a.name}_${b.name}", d.tables.map { it.name }, firstPlain = true)
        val junction = Table(newId("t"), name, Bounds(x, y), schema = a.schema)
        fun Diagram.linkFrom(parentId: String): Diagram {
            val (next, rid) = addRelationship(this, parentId, junction.id)!!
            val fkIds = next.relationships.single { it.id == rid }.columns.map { it.childColumnId }.toSet()
            return updateRelationship(next, rid) { it.copy(onDelete = ReferentialAction.CASCADE) }.let { linked ->
                updateTable(linked, junction.id) { t -> t.copy(columns = t.columns.map { if (it.id in fkIds) it.copy(primaryKey = true) else it }) }
            }
        }
        // the primary key flags of the first FK columns put the second ones behind them
        return d.copy(tables = d.tables + junction).linkFrom(aId).linkFrom(bId) to junction.id
    }

    /** New bendpoint at position [index] of the bendpoint list. */
    fun insertBendpoint(d: Diagram, relationshipId: String, index: Int, p: Point): Diagram = updateRelationship(d, relationshipId) { r ->
        val at = index.coerceIn(0, r.bendpoints.size)
        r.copy(bendpoints = r.bendpoints.take(at) + p + r.bendpoints.drop(at))
    }

    fun moveBendpoint(d: Diagram, relationshipId: String, index: Int, p: Point): Diagram = updateRelationship(d, relationshipId) { r ->
        if (index !in r.bendpoints.indices) r else r.copy(bendpoints = r.bendpoints.toMutableList().apply { set(index, p) })
    }

    fun removeBendpoint(d: Diagram, relationshipId: String, index: Int): Diagram = updateRelationship(d, relationshipId) { r ->
        r.copy(bendpoints = r.bendpoints.filterIndexed { i, _ -> i != index })
    }

    /** Sets the routing (e.g. computed orthogonal); `null` anchors = automatic. */
    fun setRoute(d: Diagram, relationshipId: String, parentAnchor: Anchor?, childAnchor: Anchor?, bendpoints: List<Point>): Diagram =
        updateRelationship(d, relationshipId) { it.copy(parentAnchor = parentAnchor, childAnchor = childAnchor, bendpoints = bendpoints) }

    /** Back to the straight center-to-center connection. */
    fun resetRoute(d: Diagram, relationshipId: String): Diagram = setRoute(d, relationshipId, null, null, emptyList())

    /**
     * Deletes the relationship with its FK columns unless another relationship uses them
     * or the columns existed before the relationship ([Relationship.ownsColumns]).
     */
    fun deleteRelationship(d: Diagram, relationshipId: String): Diagram {
        val r = d.relationships.firstOrNull { it.id == relationshipId } ?: return d
        val rest = d.copy(relationships = d.relationships.filter { it.id != relationshipId })
        if (!r.ownsColumns) return rest
        val stillUsed = rest.relationships.filter { it.childTableId == r.childTableId }.flatMap { o -> o.columns.map { it.childColumnId } }.toSet()
        return deleteColumns(rest, r.childTableId, r.columns.map { it.childColumnId }.filter { it !in stillUsed }.toSet())
    }

    /** Type of an FK column in [d]'s database: key-generating types (serial …) become their base type. */
    fun foreignKeyType(d: Diagram, type: String): String = DialectConfig.of(d.database).typeSystem.foreignKeyType(type)

    private fun uniqueName(base: String, existing: List<String>, firstPlain: Boolean = false): String =
        uniqueName(base, existing.map { it.lowercase() }.toSet(), firstPlain)

    /** [base] with the first free number (or as it is with [firstPlain] if free); [taken]: the names in lower case. */
    internal fun uniqueName(base: String, taken: Set<String>, firstPlain: Boolean = false): String {
        if (firstPlain && base.lowercase() !in taken) return base
        return generateSequence(1) { it + 1 }.map { "$base$it" }.first { it.lowercase() !in taken }
    }
}
