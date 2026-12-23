package org.ermaster2.postgres

import org.ermaster2.dialect.DerivedColumn
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ViewColumnsTest {

    private val project = Table(
        "t1", "project", Bounds(0, 0),
        columns = listOf(Column("p1", "id", "bigserial"), Column("p2", "name", "varchar(64)"), Column("p3", "created", "timestamptz")),
    )
    private val task = Table(
        "t2", "task", Bounds(0, 0), schema = "work",
        columns = listOf(Column("k1", "id", "bigint"), Column("k2", "project_id", "bigint"), Column("k3", "Title", "text")),
    )

    private fun view(sql: String, id: String = "v", name: String = "v", columns: List<Column> = emptyList()) =
        Table(id, name, Bounds(0, 0), columns = columns, view = ViewDefinition(sql))

    private fun columns(sql: String, vararg more: Table): List<DerivedColumn> {
        val v = view(sql)
        val result = ViewColumns.analyze(Diagram(listOf(project, task, v) + more), v)
        assertIs<ViewAnalysis.Columns>(result, result.toString())
        return result.columns
    }

    @Test
    fun `names follow PostgreSQL, types come from the tables`() {
        assertEquals(
            listOf(
                DerivedColumn("id", "bigint"), // bigserial becomes bigint
                DerivedColumn("project_name", "varchar(64)"),
                DerivedColumn("Title", "text"), // quoted identifier keeps its spelling
                DerivedColumn("count", "bigint"),
                DerivedColumn("created", "date"),
                DerivedColumn("?column?", null),
                DerivedColumn("label", "text"),
            ),
            columns(
                """SELECT p.id, p.name AS project_name, t."Title", count(*), p.created::date, p.id + 1, 'x' AS label
                   FROM project p JOIN work.task t ON t.project_id = p.id GROUP BY 1, 2, 3, 5""",
            ),
        )
    }

    @Test
    fun `star, table star, subqueries, WITH and UNION`() {
        assertEquals(listOf("id", "name", "created"), columns("SELECT * FROM project").map { it.name })
        assertEquals(listOf("id", "project_id", "Title", "name"), columns("SELECT t.*, p.name FROM work.task t, project p").map { it.name })
        assertEquals(
            listOf(DerivedColumn("n", "varchar(64)"), DerivedColumn("c", "bigint")),
            columns("SELECT s.n, s.c FROM (SELECT name AS n, count(*) AS c FROM project GROUP BY name) s"),
        )
        assertEquals(
            listOf(DerivedColumn("pid", "bigint"), DerivedColumn("tasks", "bigint")),
            columns("WITH x (pid, tasks) AS (SELECT project_id, count(*) FROM work.task GROUP BY project_id) SELECT * FROM x"),
        )
        assertEquals(listOf(DerivedColumn("id", "bigint")), columns("SELECT id FROM project UNION SELECT id FROM work.task"))
        assertEquals(listOf(DerivedColumn("max", "timestamptz")), columns("SELECT max(created) FROM project;"))
        assertEquals(listOf(DerivedColumn("min", "text"), DerivedColumn("n", "varchar")), columns("SELECT min(name), coalesce(name, '') AS n FROM project"))
    }

    @Test
    fun `a view reading another view uses that view's query`() {
        val base = view("SELECT id, name FROM project", id = "v0", name = "base")
        assertEquals(listOf(DerivedColumn("name", "varchar(64)")), columns("SELECT name FROM base", base))
    }

    @Test
    fun `unknown tables give hints, unresolvable stars and syntax errors fail`() {
        val v = view("SELECT x.a, b FROM nowhere x")
        val result = ViewColumns.analyze(Diagram(listOf(v)), v)
        assertIs<ViewAnalysis.Columns>(result)
        assertEquals(listOf(DerivedColumn("a", null), DerivedColumn("b", null)), result.columns)
        assertTrue(result.hints.any { "nowhere" in it }, result.hints.toString())

        val star = view("SELECT * FROM nowhere")
        assertIs<ViewAnalysis.Failed>(ViewColumns.analyze(Diagram(listOf(star)), star))
        val broken = view("SELEKT 1")
        assertIs<ViewAnalysis.Failed>(ViewColumns.analyze(Diagram(listOf(broken)), broken))

        val dup = view("SELECT p.id, t.id FROM project p, work.task t")
        val dupResult = ViewColumns.analyze(Diagram(listOf(project, task, dup)), dup)
        assertIs<ViewAnalysis.Columns>(dupResult)
        assertTrue(dupResult.hints.any { "mehrfach" in it })
    }

    @Test
    fun `refresh keeps IDs, comments and hand-entered types by name, and leaves failing views alone`() {
        val old = listOf(Column("c1", "name", "text", comment = "Anzeigename"), Column("c2", "gone", "int"), Column("c3", "total", "numeric(10,2)"))
        val v = view("SELECT name, sum(id) AS total, id FROM project", columns = old)
        val failing = view("SELEKT", id = "v2", name = "v2", columns = old)
        val d = Diagram(listOf(project, v, failing))
        val refreshed = ViewColumns.refresh(d)
        val cols = refreshed.table("v")!!.columns
        assertEquals(listOf("name", "total", "id"), cols.map { it.name })
        assertEquals(listOf("c1", "c3"), cols.take(2).map { it.id })
        assertEquals(listOf("varchar(64)", "numeric(10,2)", "bigint"), cols.map { it.type }) // sum() has no type: hand-entered type stays
        assertEquals("Anzeigename", cols[0].comment)
        assertEquals(old, refreshed.table("v2")!!.columns)
        // nothing to change: same instance (no extra undo step)
        assertSame(refreshed, ViewColumns.refresh(refreshed))
        // typing "SELECT name, i" on the way to "…, id": the comment of id survives via the step start
        val start = Diagram(listOf(project, view("SELECT name, id FROM project", columns = listOf(Column("c1", "name", "varchar(64)"), Column("c9", "id", "bigint", comment = "Schlüssel")))))
        val typing = ViewColumns.refresh(start.copy(tables = start.tables.map { if (it.id == "v") it.copy(view = ViewDefinition("SELECT name, i FROM project")) else it }), start)
        assertEquals(listOf("name", "i"), typing.table("v")!!.columns.map { it.name })
        val done = ViewColumns.refresh(typing.copy(tables = typing.tables.map { if (it.id == "v") it.copy(view = ViewDefinition("SELECT name, id FROM project")) else it }), start)
        assertEquals(Column("c9", "id", "bigint", comment = "Schlüssel"), done.table("v")!!.columns[1])

        val noViews = Diagram(listOf(project))
        assertSame(noViews, ViewColumns.refresh(noViews))
    }

    @Test
    fun `Oracle and SQL Server get their own type for count and none for other expressions`() {
        val station = Table("t1", "station", Bounds(0, 0), columns = listOf(Column("s1", "id", "number(6)"), Column("s2", "name", "varchar2(80 char)")))
        val v = view("SELECT s.id, s.name, COUNT(*) AS bikes, lower(s.name) AS low, 1 AS one FROM station s GROUP BY s.id, s.name")
        for ((database, count) in listOf(Database.ORACLE to "number", Database.SQLSERVER to "int")) {
            val result = ViewColumns.analyze(Diagram(listOf(station, v), database = database), v)
            assertIs<ViewAnalysis.Columns>(result, result.toString())
            assertEquals(listOf("number(6)", "varchar2(80 char)", count, null, null), result.columns.map { it.type }, database.id)
        }
    }

    @Test
    fun `an unqualified name means the table in the default schema`() {
        fun table(id: String, schema: String?, type: String) = Table(id, "customer", Bounds(0, 0), schema = schema, columns = listOf(Column("$id-1", "email", type)))
        fun type(default: String?, from: String, vararg tables: Table): String? {
            val v = view("SELECT email FROM $from")
            val result = ViewColumns.analyze(Diagram(tables.toList() + v, defaultSchema = default), v)
            return assertIs<ViewAnalysis.Columns>(result).columns.single().type
        }
        val archived = table("t1", "archive", "text")
        val own = table("t2", null, "varchar(9)")
        assertEquals("varchar(9)", type("sales", "customer", archived, own))
        assertEquals("varchar(9)", type("sales", "sales.customer", archived, own))
        assertEquals("text", type("sales", "archive.customer", archived, own))
        assertEquals("varchar(9)", type(null, "customer", table("t1", "public", "text"), own))
        assertEquals("text", type(null, "public.customer", own, table("t1", "public", "text")))
        // the only one of that name is found in any schema
        assertEquals("text", type("sales", "customer", archived))
    }
}
