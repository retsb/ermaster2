package org.ermaster2.edit

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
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
import org.ermaster2.model.RowSecurity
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
    fun `new table has a unique name and an identity primary key`() {
        val (d1, id1) = DiagramEdits.addTable(base, 10, 20)
        val (d2, id2) = DiagramEdits.addTable(d1, 10, 20)
        assertEquals("table1", d2.table(id1)!!.name)
        assertEquals("table2", d2.table(id2)!!.name)
        assertEquals(Bounds(10, 20), d2.table(id1)!!.bounds)
        assertTrue(d2.table(id1)!!.columns.single().let { it.primaryKey && it.identity != null })
    }

    @Test
    fun `new tables and foreign keys follow the database of the model`() {
        val (pg, pgId) = DiagramEdits.addTable(Diagram(), 0, 0)
        assertEquals(Column("x", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT), pg.table(pgId)!!.columns.single().copy(id = "x"))
        val (lite, liteId) = DiagramEdits.addTable(Diagram(database = Database.SQLITE), 0, 0)
        // INTEGER PRIMARY KEY generates keys in SQLite by itself
        assertEquals(Column("x", "id", "INTEGER", notNull = true, primaryKey = true), lite.table(liteId)!!.columns.single().copy(id = "x"))
        assertEquals("integer", DiagramEdits.foreignKeyType(pg, "serial"))
        assertEquals("serial", DiagramEdits.foreignKeyType(lite, "serial"))
    }

    @Test
    fun `note connections link a note with a table or note and disappear with their ends`() {
        val notes = base.copy(notes = listOf(Note("n1", "a", Bounds(0, 200)), Note("n2", "b", Bounds(200, 200))))
        // from the table to the note is stored with the note first
        val (d, cid) = DiagramEdits.addNoteConnection(notes, "t1", "n1")!!
        assertEquals(NoteConnection(cid, "n1", "t1"), d.noteConnections.single())
        val (d2, _) = DiagramEdits.addNoteConnection(d, "n1", "n2")!!
        assertEquals(2, d2.noteConnections.size)

        assertNull(DiagramEdits.addNoteConnection(d, "n1", "t1"), "exists already")
        assertNull(DiagramEdits.addNoteConnection(d, "t1", "n1"), "exists already, other direction")
        assertNull(DiagramEdits.addNoteConnection(d, "t1", "t2"), "no note involved")
        assertNull(DiagramEdits.addNoteConnection(d, "n1", "n1"))
        assertNull(DiagramEdits.addNoteConnection(d, "n1", "missing"))

        assertTrue(DiagramEdits.delete(d2, setOf("t1")).noteConnections.single().targetId == "n2")
        assertTrue(DiagramEdits.delete(d2, setOf("n1")).noteConnections.isEmpty())
        assertEquals(1, DiagramEdits.delete(d2, setOf(cid)).noteConnections.size)
    }

    @Test
    fun `views get unique names across tables and take part in no relationship`() {
        val (d, vid) = DiagramEdits.addView(base.copy(tables = base.tables + Table("t9", "view1", Bounds(0, 0))), 5, 6)
        val v = d.table(vid)!!
        assertEquals("view2", v.name)
        assertEquals(Bounds(5, 6), v.bounds)
        assertTrue(v.isView && v.columns.isEmpty())
        val withPk = DiagramEdits.updateTable(d, vid) { it.copy(columns = listOf(Column("vc", "id", "bigint", primaryKey = true))) }
        assertNull(DiagramEdits.addRelationship(withPk, "t1", vid))
        assertNull(DiagramEdits.addRelationship(withPk, vid, "t1"))
        assertNull(DiagramEdits.addManyToMany(withPk, "t1", vid, 0, 0))
        assertTrue(ExistingColumnsRelationship.referenceKeys(withPk.table(vid)!!).isEmpty())
        assertEquals(
            ColumnPairProblem.VIEW,
            ExistingColumnsRelationship.problem(withPk, "t1", vid, listOf(org.ermaster2.model.ColumnPair("vc", "p1"))),
        )
    }

    @Test
    fun `N to M creates a junction table whose FK columns form the primary key`() {
        val (d, jid) = DiagramEdits.addManyToMany(base, "t1", "t2", 100, 200)!!
        val j = d.table(jid)!!
        assertEquals("project_task", j.name)
        assertEquals(Bounds(100, 200), j.bounds)
        assertEquals(listOf("project_id", "task_id"), j.columns.map { it.name })
        assertEquals(listOf("bigint", "bigint"), j.columns.map { it.type }) // bigserial becomes bigint
        assertTrue(j.columns.all { it.primaryKey && it.notNull })
        val rs = d.relationships.filter { it.childTableId == jid }
        assertEquals(listOf("t1", "t2"), rs.map { it.parentTableId })
        assertTrue(rs.all { it.onDelete == ReferentialAction.CASCADE && it.ownsColumns })
        assertEquals(base.tables, d.tables.dropLast(1)) // the two tables stay unchanged

        // a second junction gets its own name; deleting it removes both relationships
        val (d2, jid2) = DiagramEdits.addManyToMany(d, "t1", "t2", 0, 0)!!
        assertEquals("project_task1", d2.table(jid2)!!.name)
        assertEquals(d, DiagramEdits.delete(d2, setOf(jid2)))
    }

    @Test
    fun `N to M of a table with itself and without primary key`() {
        val (d, jid) = DiagramEdits.addManyToMany(base, "t1", "t1", 0, 0)!!
        assertEquals("project_project", d.table(jid)!!.name)
        assertEquals(listOf("project_id", "project2_id"), d.table(jid)!!.columns.map { it.name })
        val noPk = base.copy(tables = base.tables + Table("t3", "log", Bounds(0, 0), columns = listOf(Column("l1", "text", "text"))))
        assertNull(DiagramEdits.addManyToMany(noPk, "t1", "t3", 0, 0))
    }

    @Test
    fun `1 to N creates FK columns with base type after the primary key`() {
        val (d, rid) = withFk()
        val t = d.table("t2")!!
        assertEquals(listOf("id", "project_id", "title"), t.columns.map { it.name })
        val fk = t.columns[1]
        assertEquals("bigint", fk.type)
        assertTrue(fk.notNull)
        val r = d.relationships.single { it.id == rid }
        assertEquals(fk.id, r.columns.single().childColumnId)
        assertEquals("p1", r.columns.single().parentColumnId)
        // a second relationship gets its own column name
        val (d2, _) = DiagramEdits.addRelationship(d, "t1", "t2")!!
        assertEquals(listOf("id", "project2_id", "project_id", "title"), d2.table("t2")!!.columns.map { it.name })
    }

    @Test
    fun `self relationship is optional`() {
        val (d, rid) = DiagramEdits.addRelationship(base, "t1", "t1")!!
        val fk = d.table("t1")!!.columns.single { it.name == "parent_id" }
        assertFalse(fk.notNull)
        assertEquals(Cardinality.ZERO_OR_ONE, d.relationships.single { it.id == rid }.parentCardinality)
    }

    @Test
    fun `further self relationships number the role`() {
        val d = (1..3).fold(base) { acc, _ -> DiagramEdits.addRelationship(acc, "t1", "t1")!!.first }
        assertEquals(listOf("id", "parent3_id", "parent2_id", "parent_id", "name"), d.table("t1")!!.columns.map { it.name })
    }

    @Test
    fun `a composite key gets one number for all its FK columns`() {
        val order = Table(
            "t3", "order_line", Bounds(0, 0),
            columns = listOf(Column("o1", "a", "int", primaryKey = true), Column("o2", "b", "int", primaryKey = true)),
        )
        // only parent_b is taken, yet the whole relationship moves on to parent2_
        val withB = order.copy(columns = order.columns + Column("o3", "Parent_B", "int"))
        val (d, _) = DiagramEdits.addRelationship(Diagram(tables = listOf(withB)), "t3", "t3")!!
        assertEquals(listOf("a", "b", "parent2_a", "parent2_b", "Parent_B"), d.table("t3")!!.columns.map { it.name })
    }

    @Test
    fun `no relationship without primary key`() {
        val noPk = base.copy(tables = listOf(project.copy(columns = listOf(Column("x", "x", "text"))), task))
        assertNull(DiagramEdits.addRelationship(noPk, "t1", "t2"))
    }

    @Test
    fun `deleting several tables keeps the foreign key columns another relationship still uses`() {
        fun table(id: String, vararg columns: String) = Table(id, id, Bounds(0, 0), columns = columns.map { Column("$id.$it", it, "integer") })
        fun relationship(id: String, parent: String, column: String, owns: Boolean = true) =
            Relationship(id, id, parent, "child", listOf(ColumnPair("child.$column", "$parent.id")), ownsColumns = owns)
        val d = Diagram(
            listOf(table("a", "id"), table("b", "id"), table("c", "id"), table("child", "x", "y", "z")),
            listOf(relationship("r1", "a", "x"), relationship("r2", "b", "y"), relationship("r3", "c", "y"), relationship("r4", "b", "z", owns = false)),
        )
        val result = DiagramEdits.delete(d, setOf("a", "b"))
        assertEquals(listOf("c", "child"), result.tables.map { it.id })
        assertEquals(listOf("y", "z"), result.table("child")!!.columns.map { it.name })
        assertEquals(listOf("r3"), result.relationships.map { it.id })
    }

    @Test
    fun `deleting a table in a chain of foreign keys leaves no orphaned columns`() {
        fun table(id: String, vararg columns: String) = Table(id, id, Bounds(0, 0), columns = columns.map { Column("$id.$it", it, "integer") })
        // b's key is its foreign key to a, and c refers to it
        val chain = Diagram(
            listOf(table("a", "id"), table("b", "a_id"), table("c", "id", "a_id")),
            listOf(
                Relationship("r1", null, "a", "b", listOf(ColumnPair("b.a_id", "a.id"))),
                Relationship("r2", null, "b", "c", listOf(ColumnPair("c.a_id", "b.a_id"))),
            ),
        )
        assertEquals(listOf("id"), DiagramEdits.delete(chain, setOf("a", "b")).table("c")!!.columns.map { it.name })

        // the composite key K keeps a pair, but no longer uses c.x
        val composite = Diagram(
            listOf(table("a", "id"), table("a2", "id"), table("b", "id", "a_id"), table("c", "x", "y")),
            listOf(
                Relationship("r1", null, "a", "b", listOf(ColumnPair("b.a_id", "a.id"))),
                Relationship("r2", null, "a2", "c", listOf(ColumnPair("c.x", "a2.id"))),
                Relationship("K", null, "b", "c", listOf(ColumnPair("c.x", "b.a_id"), ColumnPair("c.y", "b.id")), ownsColumns = false),
            ),
        )
        val result = DiagramEdits.delete(composite, setOf("a", "a2"))
        assertEquals(listOf("y"), result.table("c")!!.columns.map { it.name })
        assertEquals(listOf(ColumnPair("c.y", "b.id")), result.relationships.single().columns)
    }

    @Test
    fun `deleting a relationship removes its FK columns including index`() {
        val (d, rid) = withFk()
        val fkId = d.table("t2")!!.columns[1].id
        val indexed = DiagramEdits.updateTable(d, "t2") { it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn(fkId))))) }
        val result = DiagramEdits.deleteRelationship(indexed, rid)
        assertEquals(listOf("id", "title"), result.table("t2")!!.columns.map { it.name })
        assertTrue(result.table("t2")!!.indexes.isEmpty())
        assertTrue(result.relationships.isEmpty())
    }

    @Test
    fun `deleting a table removes relationships, FK columns and category entries`() {
        val (d, _) = withFk()
        val result = DiagramEdits.delete(d, setOf("t1"))
        assertEquals(listOf("t2"), result.tables.map { it.id })
        assertTrue(result.relationships.isEmpty())
        assertEquals(listOf("id", "title"), result.table("t2")!!.columns.map { it.name })
        assertEquals(listOf("t2"), result.categories.single().nodeIds)
    }

    @Test
    fun `deleting a column cleans up unique constraints and FK pairs`() {
        val (d, _) = withFk()
        val withUnique = DiagramEdits.updateTable(d, "t1") { it.copy(uniqueConstraints = listOf(UniqueConstraint("u", null, listOf("p1", "p2")))) }
        val result = DiagramEdits.deleteColumns(withUnique, "t1", setOf("p1"))
        assertEquals(listOf("p2"), result.table("t1")!!.uniqueConstraints.single().columnIds)
        assertTrue(result.relationships.isEmpty(), "relationship without column pair is dropped")
        assertEquals(3, result.table("t2")!!.columns.size, "FK-Spalte im Kind bleibt als normale Spalte")
    }

    @Test
    fun `moving takes bendpoints along only when both ends move`() {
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
    fun `add and reorder columns`() {
        val (d, id) = DiagramEdits.addColumn(base, "t1", afterColumnId = "p1")
        assertEquals(listOf("id", "column1", "name"), d.table("t1")!!.columns.map { it.name })
        val moved = DiagramEdits.moveColumn(d, "t1", id, 5)
        assertEquals(listOf("id", "name", "column1"), moved.table("t1")!!.columns.map { it.name })
    }

    @Test
    fun `a new column has a type the database knows`() {
        for (database in Database.entries) {
            val (d, id) = DiagramEdits.addColumn(Diagram(listOf(Table("t", "t", Bounds(0, 0), columns = listOf(Column("c", "id", DialectConfig.of(database).types.newColumn)))), database = database), "t")
            assertEquals(emptyList(), ModelCheck.check(d).map { it.message }, database.id)
            assertEquals(if (database == Database.ORACLE) "varchar2(255)" else DialectConfig.of(database).types.newColumn, d.table("t")!!.column(id)!!.type)
        }
    }

    @Test
    fun `create, change and delete indexes and constraints`() {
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
    fun `deleting a column also removes it from INCLUDE, expression elements stay`() {
        val d = DiagramEdits.updateTable(base, "t1") {
            it.copy(indexes = listOf(Index("i", "ix", columns = listOf(IndexColumn(null, expression = "lower(name)")), includeColumnIds = listOf("p2"))))
        }
        val index = DiagramEdits.deleteColumns(d, "t1", setOf("p2")).table("t1")!!.indexes.single()
        assertEquals(emptyList(), index.includeColumnIds)
        assertEquals("lower(name)", index.columns.single().expression)
    }

    @Test
    fun `fit to content drops the stored size of the given tables and notes only`() {
        val d = Diagram(
            tables = listOf(Table("t1", "a", Bounds(10, 20, 300, 80)), Table("t2", "b", Bounds(0, 0, 250))),
            notes = listOf(Note("n1", "x", Bounds(5, 5, 120, 60))),
        )
        val fitted = DiagramEdits.fitToContent(d, setOf("t1", "n1"))
        assertEquals(listOf(Bounds(10, 20), Bounds(0, 0, 250)), fitted.tables.map { it.bounds })
        assertEquals(Bounds(5, 5), fitted.notes.single().bounds)
    }

    @Test
    fun `several tables change their schema together`() {
        val d = DiagramEdits.setSchema(base, setOf("t1", "t2"), "sales")
        assertEquals(listOf("sales", "sales"), d.tables.map { it.schema })
        assertEquals(listOf(null, "sales"), DiagramEdits.setSchema(d, setOf("t1"), "").tables.map { it.schema })
        // a category tab shows the same names as the whole diagram
        assertEquals("sales", CategoryEdits.view(base.copy(defaultSchema = "sales"), "cat").defaultSchema)
    }

    @Test
    fun `the first policy turns row-level security on, a later one leaves the switch alone`() {
        val table = Table("rls", "doc", Bounds(0, 0))
        val (one, first) = DiagramEdits.addPolicy(Diagram(listOf(table)), "rls")
        assertEquals(RowSecurity(enabled = true, policies = listOf(Policy(first, "doc_policy"))), one.tables.single().rowSecurity)
        val off = DiagramEdits.updateTable(one, "rls") { it.copy(rowSecurity = it.rowSecurity.copy(enabled = false)) }
        val (two, second) = DiagramEdits.addPolicy(off, "rls")
        assertEquals(RowSecurity(policies = listOf(Policy(first, "doc_policy"), Policy(second, "doc_policy_2"))), two.tables.single().rowSecurity)
        val changed = DiagramEdits.updatePolicy(two, "rls", second) { it.copy(using = "true") }
        assertEquals(listOf("", "true"), changed.tables.single().rowSecurity.policies.map { it.using })
        assertEquals(listOf(second), DiagramEdits.deleteTableItem(changed, "rls", first).tables.single().rowSecurity.policies.map { it.id })
        // a copy gets policies of its own, and the search finds them
        val pasted = ClipboardEdits.paste(changed, changed, 10, 10).first.tables.last().rowSecurity.policies
        assertEquals(listOf("doc_policy", "doc_policy_2"), pasted.map { it.name })
        assertTrue(pasted.none { it.id in setOf(first, second) })
        assertEquals(listOf("Policy doc_policy_2 (doc)"), DiagramSearch.find(changed, "policy_2").map { it.label })
    }
}
