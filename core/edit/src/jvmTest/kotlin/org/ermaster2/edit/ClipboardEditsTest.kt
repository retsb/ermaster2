package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.Point
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClipboardEditsTest {

    private val project = Table(
        "t1", "project", Bounds(0, 0), primaryKeyName = "project_pk",
        columns = listOf(Column("p1", "id", "bigint", notNull = true, primaryKey = true), Column("p2", "name", "text", unique = true, uniqueName = "project_name_uq")),
        indexes = listOf(Index("i1", "project_name_idx", columns = listOf(IndexColumn("p2")), includeColumnIds = listOf("p1"))),
        uniqueConstraints = listOf(UniqueConstraint("u1", "project_uq", listOf("p1", "p2"))),
    )
    private val task = Table("t2", "task", Bounds(300, 0), columns = listOf(Column("k1", "id", "bigint", primaryKey = true)))
    private val base: Diagram = DiagramEdits.addRelationship(
        Diagram(tables = listOf(project, task), notes = listOf(Note("n1", "Hinweis", Bounds(0, 200)))), "t1", "t2",
    )!!.first.let { d -> DiagramEdits.updateRelationship(d, d.relationships.single().id) { it.copy(bendpoints = listOf(Point(150, 50))) } }

    @Test
    fun `fragment contains only relationships between selected tables`() {
        assertTrue(ClipboardEdits.extract(base, setOf("t1", "n1")).relationships.isEmpty())
        val both = ClipboardEdits.extract(base, setOf("t1", "t2"))
        assertEquals(1, both.relationships.size)
        assertTrue(both.notes.isEmpty())
    }

    @Test
    fun `pasted tables stay in their schema`() {
        val source = Diagram(tables = listOf(project, task.copy(schema = "hr")), defaultSchema = "sales")
        fun schemas(from: Diagram, to: Diagram) = ClipboardEdits.paste(to, ClipboardEdits.extract(from, setOf("t1", "t2")), 0, 0).first.tables.map { it.schema }
        assertEquals(listOf(null, "hr"), schemas(source, Diagram(defaultSchema = "sales")))
        assertEquals(listOf("sales", null), schemas(source, Diagram(defaultSchema = "hr")))
        assertEquals(listOf("sales", "hr"), schemas(source, Diagram()))
        // nothing says where the table was: it goes into the default schema
        assertEquals(listOf(null, "hr"), schemas(source.copy(defaultSchema = null), Diagram(defaultSchema = "shop")))
        // the usual schema of another database is not a particular one
        assertEquals(listOf(null, "hr"), schemas(source.copy(defaultSchema = "public"), Diagram(database = Database.SQLSERVER, defaultSchema = "dbo")))
        val explicit = source.copy(tables = listOf(project.copy(schema = "public"), task))
        assertEquals(listOf(null, "sales"), schemas(explicit, Diagram(database = Database.SQLSERVER, defaultSchema = "dbo")))
        assertEquals(listOf("dbo", null), schemas(explicit, Diagram(database = Database.SQLSERVER, defaultSchema = "sales")))
        assertEquals(listOf(null, "hr"), schemas(source, Diagram(database = Database.SQLITE)))
        // duplicating within a model changes nothing
        val twice = ClipboardEdits.paste(source, ClipboardEdits.extract(source, setOf("t1", "t2")), 30, 30).first
        assertEquals(listOf(null, "hr", null, "hr"), twice.tables.map { it.schema })
    }

    @Test
    fun `note connections are copied when both ends are, and point to the copies`() {
        val (d, _) = DiagramEdits.addNoteConnection(base, "n1", "t1")!!
        assertTrue(ClipboardEdits.extract(d, setOf("n1")).noteConnections.isEmpty())
        val fragment = ClipboardEdits.extract(d, setOf("n1", "t1"))
        assertEquals(1, fragment.noteConnections.size)
        val (pasted, ids) = ClipboardEdits.paste(d, fragment, 30, 30)
        val copy = pasted.noteConnections.last()
        assertEquals(2, pasted.noteConnections.size)
        assertEquals(ids, setOf(copy.noteId, copy.targetId))
    }

    @Test
    fun `paste assigns new IDs and names and offsets everything`() {
        val (d, newIds) = ClipboardEdits.paste(base, ClipboardEdits.extract(base, setOf("t1", "t2", "n1")), 30, 40)
        assertEquals(3, newIds.size)
        assertEquals(listOf("project", "task", "project_2", "task_2"), d.tables.map { it.name })
        val copy = d.tables[2]
        assertEquals(Bounds(30, 40), copy.bounds)
        assertTrue(copy.columns.none { c -> c.id in setOf("p1", "p2") })
        assertEquals("project_pk_2", copy.primaryKeyName)
        assertEquals("project_name_uq_2", copy.columns[1].uniqueName)
        assertEquals("project_name_idx_2", copy.indexes.single().name)
        assertEquals(listOf(copy.columns[1].id), copy.indexes.single().columns.map { it.columnId })
        assertEquals(listOf(copy.columns[0].id), copy.indexes.single().includeColumnIds)
        assertEquals("project_uq_2", copy.uniqueConstraints.single().name)

        val r = d.relationships[1]
        assertEquals(copy.id to d.tables[3].id, r.parentTableId to r.childTableId)
        assertEquals(copy.columns[0].id, r.columns.single().parentColumnId)
        assertTrue(d.tables[3].column(r.columns.single().childColumnId) != null)
        assertEquals(listOf(Point(180, 90)), r.bendpoints)
        assertEquals(Bounds(30, 240), d.notes[1].bounds)
        // all IDs in the diagram are unique
        val ids = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `color, size and routing`() {
        val colored = DiagramEdits.setColor(base, setOf("t1", "n1"), Rgb(1, 2, 3))
        assertEquals(Rgb(1, 2, 3), colored.table("t1")!!.color)
        assertEquals(Rgb(1, 2, 3), colored.notes.single().color)

        val sized = DiagramEdits.resize(base, "n1", 200, 10)
        assertEquals(Bounds(0, 200, 200, 40), sized.notes.single().bounds)
        assertEquals(Bounds(0, 0, 250, null), DiagramEdits.resize(base, "t1", 250, 999).table("t1")!!.bounds)

        val rid = base.relationships.single().id
        val two = DiagramEdits.insertBendpoint(base, rid, 0, Point(1, 1))
        assertEquals(listOf(Point(1, 1), Point(150, 50)), two.relationships.single().bendpoints)
        val moved = DiagramEdits.moveBendpoint(two, rid, 1, Point(9, 9))
        assertEquals(listOf(Point(1, 1), Point(9, 9)), moved.relationships.single().bendpoints)
        assertEquals(listOf(Point(9, 9)), DiagramEdits.removeBendpoint(moved, rid, 0).relationships.single().bendpoints)
        assertTrue(DiagramEdits.resetRoute(moved, rid).relationships.single().let { it.bendpoints.isEmpty() && it.parentAnchor == null })
    }

    @Test
    fun `paste at a point puts the top left element there and keeps the arrangement`() {
        val fragment = ClipboardEdits.extract(base, setOf("t1", "t2", "n1"))
        val (d, ids) = ClipboardEdits.pasteAt(base, fragment, 1000, 500)
        val pasted = d.tables.filter { it.id in ids }.associate { it.name to it.bounds } + d.notes.filter { it.id in ids }.associate { "note" to it.bounds }
        assertEquals(Bounds(1000, 500), pasted["project_2"])
        assertEquals(Bounds(1300, 500), pasted["task_2"])
        assertEquals(Bounds(1000, 700), pasted["note"])
    }
}
