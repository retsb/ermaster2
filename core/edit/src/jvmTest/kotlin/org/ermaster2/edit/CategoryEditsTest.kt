package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Point
import org.ermaster2.model.Rgb
import org.ermaster2.model.Table
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CategoryEditsTest {

    private val project = Table("t1", "project", Bounds(0, 0), columns = listOf(Column("p1", "id", "bigint", notNull = true, primaryKey = true)))
    private val task = Table("t2", "task", Bounds(300, 0), columns = listOf(Column("k1", "id", "bigint", notNull = true, primaryKey = true)))
    private val user = Table("t3", "users", Bounds(600, 0), columns = listOf(Column("u1", "id", "bigint", notNull = true, primaryKey = true)))
    private val base: Diagram = Diagram(tables = listOf(project, task, user), notes = listOf(Note("n1", "Hinweis", Bounds(0, 200))))
        .let { DiagramEdits.addRelationship(it, "t1", "t2")!!.first }
        .let { DiagramEdits.addRelationship(it, "t3", "t2")!!.first }
        .let { it.copy(noteConnections = listOf(NoteConnection("nc1", "n1", "t1"), NoteConnection("nc2", "n1", "t3"))) }

    @Test
    fun `new categories are numbered, keep only existing members, and store an area only when empty`() {
        val (d1, id1) = CategoryEdits.add(base, listOf("t1", "n1", "t1", "missing"), Bounds(0, 0, 500, 300))
        val c1 = d1.categories.single { it.id == id1 }
        assertEquals("Kategorie 1", c1.name)
        assertEquals(listOf("t1", "n1"), c1.nodeIds)
        assertNull(c1.bounds)
        val (d2, id2) = CategoryEdits.add(d1, emptyList(), Bounds(10, 20, 30, 40))
        assertEquals("Kategorie 2", d2.categories.single { it.id == id2 }.name)
        assertEquals(Bounds(10, 20, 30, 40), d2.categories.single { it.id == id2 }.bounds)
    }

    @Test
    fun `membership, color, moving with members and deleting keeps the members`() {
        val (d, id) = CategoryEdits.add(base, listOf("t1"), Bounds(0, 0, 10, 10))
        val withTask = CategoryEdits.setMembership(d, id, listOf("t2", "t1"), member = true)
        assertEquals(listOf("t1", "t2"), withTask.categories.single().nodeIds)
        assertEquals(listOf("t2"), CategoryEdits.setMembership(withTask, id, listOf("t1"), member = false).categories.single().nodeIds)

        assertEquals(Rgb(1, 2, 3), DiagramEdits.setColor(d, setOf(id), Rgb(1, 2, 3)).categories.single().color)

        // members move, others stay; a stored area moves along; bendpoints between members move too
        val fixed = CategoryEdits.update(withTask, id) { it.copy(bounds = Bounds(-10, -10, 500, 100)) }
            .let { DiagramEdits.insertBendpoint(it, it.relationships.first().id, 0, Point(150, 50)) }
        val moved = CategoryEdits.move(fixed, id, 5, 7)
        assertEquals(listOf(Bounds(5, 7), Bounds(305, 7), Bounds(600, 0)), moved.tables.map { it.bounds })
        assertEquals(Bounds(-5, -3, 500, 100), moved.categories.single().bounds)
        assertEquals(listOf(Point(155, 57)), moved.relationships.first().bendpoints)
        assertSame(fixed, CategoryEdits.move(fixed, id, 0, 0))

        val deleted = DiagramEdits.delete(withTask, setOf(id))
        assertTrue(deleted.categories.isEmpty())
        assertEquals(base.tables, deleted.tables)
    }

    @Test
    fun `a category view shows its members and the lines between them only`() {
        val (d, id) = CategoryEdits.add(base, listOf("t1", "t2", "n1"), Bounds(0, 0, 10, 10))
        val view = CategoryEdits.view(d, id)
        val options = org.ermaster2.model.DdlOptions(dropTables = true)
        assertEquals(options, CategoryEdits.view(d.copy(exportOptions = options), id).exportOptions)
        assertEquals(listOf("t1", "t2"), view.tables.map { it.id })
        assertEquals(listOf("n1"), view.notes.map { it.id })
        // task's FK to users stays (FK column marking), its line is not drawn as users is not visible
        assertEquals(listOf("t1", "t3"), view.relationships.map { it.parentTableId })
        assertTrue(CategoryEdits.view(d, id).let { v -> v.relationships.all { r -> v.table(r.childTableId) != null } })
        assertEquals(listOf("nc1"), view.noteConnections.map { it.id })
        assertTrue(view.categories.isEmpty())
        assertSame(d, CategoryEdits.view(d, null))
        assertSame(d, CategoryEdits.view(d, "gone"))
    }

    @Test
    fun `imported category without members is kept as an area`() {
        val d = base.copy(categories = listOf(Category("k0", "alt", emptyList(), Bounds(0, 0, 100, 100))))
        assertTrue(CategoryEdits.view(d, "k0").tables.isEmpty())
    }
}
