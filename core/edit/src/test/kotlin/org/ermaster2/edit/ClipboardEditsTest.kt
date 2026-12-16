package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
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
    fun `Ausschnitt enthält nur Beziehungen zwischen markierten Tabellen`() {
        assertTrue(ClipboardEdits.extract(base, setOf("t1", "n1")).relationships.isEmpty())
        val both = ClipboardEdits.extract(base, setOf("t1", "t2"))
        assertEquals(1, both.relationships.size)
        assertTrue(both.notes.isEmpty())
    }

    @Test
    fun `Einfügen vergibt neue IDs, Namen und verschiebt alles`() {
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
        // alle IDs im Diagramm eindeutig
        val ids = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `Farbe, Größe und Linienführung`() {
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
}
