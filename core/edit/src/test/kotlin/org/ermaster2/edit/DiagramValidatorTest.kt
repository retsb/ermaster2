package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DiagramValidatorTest {

    private val project = Table("t1", "project", Bounds(0, 0), columns = listOf(Column("p1", "id", "bigint", primaryKey = true)))
    private val task = Table(
        "t2", "task", Bounds(0, 200),
        columns = listOf(Column("k1", "id", "bigint", primaryKey = true), Column("k2", "project_id", "bigint")),
        indexes = listOf(Index("i1", "task_idx", columns = listOf(IndexColumn("k2"), IndexColumn("gone"))), Index("i2", "draft")),
        uniqueConstraints = listOf(UniqueConstraint("u1", columnIds = listOf("k2", "gone"))),
    )
    private val good = Diagram(
        tables = listOf(project, task),
        relationships = listOf(Relationship("r1", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("k2", "p1")))),
        notes = listOf(Note("n1", "x", Bounds(300, 0))),
        categories = listOf(Category("g1", "Kern", listOf("t1", "n1"))),
        noteConnections = listOf(NoteConnection("nc1", "n1", "t1")),
    )

    @Test
    fun `a consistent diagram has no problems and stays the same instance`() {
        val clean = good.copy(tables = listOf(project, task.copy(indexes = listOf(Index("i2", "draft")), uniqueConstraints = emptyList())))
        val result = DiagramValidator.repair(clean)
        assertEquals(emptyList(), result.problems)
        assertSame(clean, result.diagram)
    }

    @Test
    fun `dangling references are removed, empty drafts stay`() {
        val broken = good.copy(
            relationships = good.relationships + listOf(
                Relationship("r2", parentTableId = "t1", childTableId = "nowhere", columns = emptyList()),
                Relationship("r3", parentTableId = "t1", childTableId = "t2", columns = listOf(ColumnPair("k2", "p1"), ColumnPair("zz", "p1"))),
                Relationship("r4", parentTableId = "t1", childTableId = "t2", columns = emptyList()),
            ),
            categories = listOf(Category("g1", "Kern", listOf("t1", "missing", "t1"))),
            noteConnections = good.noteConnections + NoteConnection("nc2", "n1", "missing") + NoteConnection("nc3", "t1", "t2"),
        )
        val result = DiagramValidator.repair(broken)
        val d = result.diagram
        assertEquals(listOf("r1", "r3", "r4"), d.relationships.map { it.id })
        assertEquals(listOf(ColumnPair("k2", "p1")), d.relationships[1].columns)
        assertEquals(listOf("t1"), d.categories.single().nodeIds)
        assertEquals(listOf("nc1"), d.noteConnections.map { it.id })
        val t = d.table("t2")!!
        assertEquals(listOf(IndexColumn("k2")), t.indexes[0].columns)
        assertEquals(Index("i2", "draft"), t.indexes[1])
        assertEquals(listOf("k2"), t.uniqueConstraints.single().columnIds)
        assertTrue(result.problems.all { it.repairable }, result.problems.toString())
        assertEquals(emptyList(), DiagramValidator.check(d))
    }

    @Test
    fun `duplicates are reported but not guessed at, views lose keys and relationships`() {
        val view = Table("v1", "v", Bounds(0, 400), columns = listOf(Column("v", "id", "bigint", primaryKey = true)), view = ViewDefinition("SELECT 1 AS id"))
        val d = good.copy(
            tables = listOf(project, task, project.copy(id = "t3"), view, Table("t1", "dup", Bounds(0, 0), columns = listOf(Column("a", "x", "int"), Column("a", "X", "int")))),
            relationships = good.relationships + Relationship("r9", parentTableId = "t1", childTableId = "v1", columns = listOf(ColumnPair("v", "p1"))),
        )
        val result = DiagramValidator.repair(d)
        val remaining = result.remaining.map { it.message }
        assertTrue(remaining.any { "„t1“ kommt mehrfach vor" in it }, remaining.toString())
        assertTrue(remaining.any { "„project“ kommt mehrfach vor" in it }, remaining.toString())
        assertTrue(remaining.any { "Spalten-ID „a“" in it }, remaining.toString())
        assertTrue(remaining.any { "Spalte „x“ kommt mehrfach vor" in it }, remaining.toString())
        assertTrue(result.diagram.table("v1")!!.columns.none { it.primaryKey })
        assertTrue(result.diagram.relationships.none { it.id == "r9" })
    }

    @Test
    fun `diff names added, changed and removed elements`() {
        val after = good.copy(
            tables = listOf(project.copy(comment = "neu"), Table("t9", "user", Bounds(0, 0))),
            relationships = emptyList(),
        )
        val diff = DiagramDiff.of(good, after)
        assertEquals(setOf("t9"), diff.added)
        assertEquals(setOf("t1"), diff.changed)
        assertEquals(setOf("t2", "r1"), diff.removed)
        assertEquals(setOf("t9", "t1"), diff.highlighted)
        assertEquals("+1 Tabelle(n), 1 Tabelle(n) geändert, −1 Tabelle(n), −1 Beziehung(en)", diff.summary)
        assertTrue(DiagramDiff.of(good, good).isEmpty)
    }
}
