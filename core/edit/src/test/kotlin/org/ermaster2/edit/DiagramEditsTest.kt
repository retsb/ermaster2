package org.ermaster2.edit

import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Point
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DiagramEditsTest {

    private val project = Table(
        "t1", "project", Bounds(0, 0),
        columns = listOf(Column("p1", "id", "bigserial", notNull = true, primaryKey = true), Column("p2", "name", "text")),
    )
    private val task = Table(
        "t2", "task", Bounds(300, 0),
        columns = listOf(Column("k1", "id", "bigint", notNull = true, primaryKey = true), Column("k2", "title", "text")),
    )
    private val base = Diagram(tables = listOf(project, task), categories = listOf(Category("cat", "alle", listOf("t1", "t2"))))

    private fun withFk(): Pair<Diagram, String> = DiagramEdits.addRelationship(base, "t1", "t2")!!

    @Test
    fun `neue Tabelle hat eindeutigen Namen und Identity-Primärschlüssel`() {
        val (d1, id1) = DiagramEdits.addTable(base, 10, 20)
        val (d2, id2) = DiagramEdits.addTable(d1, 10, 20)
        assertEquals("table1", d2.table(id1)!!.name)
        assertEquals("table2", d2.table(id2)!!.name)
        assertEquals(Bounds(10, 20), d2.table(id1)!!.bounds)
        assertTrue(d2.table(id1)!!.columns.single().let { it.primaryKey && it.identity != null })
    }

    @Test
    fun `1 zu N legt FK-Spalten mit Basistyp hinter dem Primärschlüssel an`() {
        val (d, rid) = withFk()
        val t = d.table("t2")!!
        assertEquals(listOf("id", "project_id", "title"), t.columns.map { it.name })
        val fk = t.columns[1]
        assertEquals("bigint", fk.type)
        assertTrue(fk.notNull)
        val r = d.relationships.single { it.id == rid }
        assertEquals(fk.id, r.columns.single().childColumnId)
        assertEquals("p1", r.columns.single().parentColumnId)
        // zweite Beziehung bekommt einen eigenen Spaltennamen
        val (d2, _) = DiagramEdits.addRelationship(d, "t1", "t2")!!
        assertEquals(listOf("id", "project_id1", "project_id", "title"), d2.table("t2")!!.columns.map { it.name })
    }

    @Test
    fun `Selbstbeziehung ist optional`() {
        val (d, rid) = DiagramEdits.addRelationship(base, "t1", "t1")!!
        val fk = d.table("t1")!!.columns.single { it.name == "parent_id" }
        assertFalse(fk.notNull)
        assertEquals(Cardinality.ZERO_OR_ONE, d.relationships.single { it.id == rid }.parentCardinality)
    }

    @Test
    fun `ohne Primärschlüssel keine Beziehung`() {
        val noPk = base.copy(tables = listOf(project.copy(columns = listOf(Column("x", "x", "text"))), task))
        assertNull(DiagramEdits.addRelationship(noPk, "t1", "t2"))
    }

    @Test
    fun `Beziehung löschen entfernt ihre FK-Spalten samt Index`() {
        val (d, rid) = withFk()
        val fkId = d.table("t2")!!.columns[1].id
        val indexed = DiagramEdits.updateTable(d, "t2") { it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn(fkId))))) }
        val result = DiagramEdits.deleteRelationship(indexed, rid)
        assertEquals(listOf("id", "title"), result.table("t2")!!.columns.map { it.name })
        assertTrue(result.table("t2")!!.indexes.isEmpty())
        assertTrue(result.relationships.isEmpty())
    }

    @Test
    fun `Tabelle löschen entfernt Beziehungen, FK-Spalten und Kategorie-Einträge`() {
        val (d, _) = withFk()
        val result = DiagramEdits.delete(d, setOf("t1"))
        assertEquals(listOf("t2"), result.tables.map { it.id })
        assertTrue(result.relationships.isEmpty())
        assertEquals(listOf("id", "title"), result.table("t2")!!.columns.map { it.name })
        assertEquals(listOf("t2"), result.categories.single().nodeIds)
    }

    @Test
    fun `Spalte löschen räumt Unique-Constraints und FK-Paare auf`() {
        val (d, _) = withFk()
        val withUnique = DiagramEdits.updateTable(d, "t1") { it.copy(uniqueConstraints = listOf(UniqueConstraint("u", null, listOf("p1", "p2")))) }
        val result = DiagramEdits.deleteColumns(withUnique, "t1", setOf("p1"))
        assertEquals(listOf("p2"), result.table("t1")!!.uniqueConstraints.single().columnIds)
        assertTrue(result.relationships.isEmpty(), "Beziehung ohne Spaltenpaar entfällt")
        assertEquals(3, result.table("t2")!!.columns.size, "FK-Spalte im Kind bleibt als normale Spalte")
    }

    @Test
    fun `Verschieben nimmt Knickpunkte nur mit, wenn beide Enden wandern`() {
        val (d0, rid) = withFk()
        val d = DiagramEdits.updateRelationship(d0, rid) { it.copy(bendpoints = listOf(Point(100, 100))) }
        val one = DiagramEdits.moveNodes(d, setOf("t1"), 5, 7)
        assertEquals(Bounds(5, 7), one.table("t1")!!.bounds)
        assertEquals(listOf(Point(100, 100)), one.relationships.single().bendpoints)
        val both = DiagramEdits.moveNodes(d, setOf("t1", "t2"), 5, 7)
        assertEquals(listOf(Point(105, 107)), both.relationships.single().bendpoints)
        assertSame(d, DiagramEdits.moveNodes(d, setOf("t1"), 0, 0))
    }

    @Test
    fun `Spalten hinzufügen und umsortieren`() {
        val (d, id) = DiagramEdits.addColumn(base, "t1", afterColumnId = "p1")
        assertEquals(listOf("id", "column1", "name"), d.table("t1")!!.columns.map { it.name })
        val moved = DiagramEdits.moveColumn(d, "t1", id, 5)
        assertEquals(listOf("id", "name", "column1"), moved.table("t1")!!.columns.map { it.name })
    }

    @Test
    fun `Indizes und Constraints anlegen, ändern, löschen`() {
        val (d1, i1) = DiagramEdits.addIndex(base, "t1", listOf("p2"))
        val (d2, i2) = DiagramEdits.addIndex(d1, "t1")
        assertEquals(listOf("project_idx", "project_idx1"), d2.table("t1")!!.indexes.map { it.name })
        val d3 = DiagramEdits.updateIndex(d2, "t1", i1) { it.copy(method = "gin", includeColumnIds = listOf("p1")) }
        assertEquals("gin", d3.table("t1")!!.indexes.first().method)

        val (d4, u) = DiagramEdits.addUniqueConstraint(d3, "t1", listOf("p2"))
        val (d5, k) = DiagramEdits.addCheckConstraint(d4, "t1", "length(name) > 0")
        val d6 = DiagramEdits.updateCheckConstraint(d5, "t1", k) { it.copy(name = "name_nicht_leer") }
        assertEquals("name_nicht_leer", d6.table("t1")!!.checkConstraints.single().name)

        val cleaned = listOf(i2, u, k).fold(d6) { acc, id -> DiagramEdits.deleteTableItem(acc, "t1", id) }
        assertEquals(listOf(i1), cleaned.table("t1")!!.indexes.map { it.id })
        assertTrue(cleaned.table("t1")!!.uniqueConstraints.isEmpty() && cleaned.table("t1")!!.checkConstraints.isEmpty())
    }

    @Test
    fun `Spalte löschen entfernt sie auch aus INCLUDE, Ausdrucks-Elemente bleiben`() {
        val d = DiagramEdits.updateTable(base, "t1") {
            it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn(null, expression = "lower(name)")), includeColumnIds = listOf("p2"))))
        }
        val index = DiagramEdits.deleteColumns(d, "t1", setOf("p2")).table("t1")!!.indexes.single()
        assertEquals(emptyList(), index.includeColumnIds)
        assertEquals("lower(name)", index.columns.single().expression)
    }
}
