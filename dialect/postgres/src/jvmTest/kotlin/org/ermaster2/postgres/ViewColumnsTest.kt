package org.ermaster2.postgres

import org.ermaster2.dialect.DerivedColumn
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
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

    private fun analyzed(sql: String, own: String, database: Database = Database.POSTGRESQL): ViewAnalysis {
        val v = view(sql)
        return ViewColumns.analyze(Diagram(listOf(project, task, v), database = database, sqlBlocks = listOf(SqlBlock("b", "own", SqlPosition.BEFORE_VIEWS, own))), v)
    }

    private fun derived(sql: String, own: String) = assertIs<ViewAnalysis.Columns>(analyzed(sql, own)).also { assertEquals(emptyList(), it.hints) }.columns.map { "${it.name} ${it.type}" }

    @Test
    fun `types from functions of the own SQL`() {
        val own = "CREATE FUNCTION projects_in(state text) RETURNS SETOF project LANGUAGE sql AS 'SELECT 1';"
        assertEquals(listOf("id bigint", "name varchar(64)", "title text"), derived("SELECT p.id, p.name, t.\"Title\" AS title FROM projects_in('x') p JOIN work.task t ON true", own))
        assertEquals(listOf("id bigint", "name varchar(64)", "created timestamptz"), derived("SELECT projects_in.* FROM projects_in('x')", own))
        assertEquals(listOf("id bigint"), derived("SELECT id FROM work.f()", "CREATE FUNCTION f() RETURNS work.task AS ''"))
        val table = "create function Totals(n int) returns table(Mail varchar(30), \"To, tal\" numeric(10,2)) language sql as ''"
        assertEquals(listOf("mail varchar", "To, tal numeric"), derived("SELECT * FROM TOTALS(1)", table))
        assertEquals(listOf("a varchar", "To, tal numeric", "ordinality bigint"), derived("SELECT * FROM totals(1) WITH ORDINALITY AS t(a)", table))
        assertEquals(listOf("n timestamp with time zone"), derived("SELECT * FROM f() n", "CREATE FUNCTION f() RETURNS SETOF timestamp(3) with time zone AS ''"))
        assertEquals(listOf("f text[]", "n text[]"), derived("SELECT f(), n FROM f() n", "CREATE FUNCTION f() RETURNS text[] IMMUTABLE AS ''"))
    }

    @Test
    fun `a function that returns rows of a view, also of the view that reads it`() {
        val base = view("SELECT id, name FROM project", id = "v0", name = "base")
        val v = view("SELECT * FROM f()", columns = listOf(Column("c", "old", "date")))
        fun of(result: String) = ViewColumns.analyze(Diagram(listOf(project, base, v), sqlBlocks = listOf(SqlBlock("b", "own", SqlPosition.AT_END, "CREATE FUNCTION f() RETURNS SETOF $result AS ''"))), v)
        assertEquals(listOf(DerivedColumn("id", "bigint"), DerivedColumn("name", "varchar(64)")), assertIs<ViewAnalysis.Columns>(of("base")).columns)
        assertEquals(listOf(DerivedColumn("old", "date")), assertIs<ViewAnalysis.Columns>(of("v")).columns)
    }

    @Test
    fun `the views of the database test have types for all columns`() {
        functionColumnsDiagram.tables.filter { it.id.startsWith("f") && it.isView }.also { assertEquals(10, it.size) }.forEach { v ->
            val result = assertIs<ViewAnalysis.Columns>(ViewColumns.analyze(functionColumnsDiagram, v), v.name)
            assertEquals(emptyList(), result.columns.filter { it.type == null }, v.name)
        }
    }

    @Test
    fun `a hint names a function whose result is not known`() {
        for (own in listOf(
            "", "CREATE FUNCTION f() RETURNS SETOF record AS ''", "CREATE FUNCTION f(OUT a int) RETURNS int AS ''", "CREATE FUNCTION f(a OUT int) RETURNS int AS ''", "CREATE FUNCTION f(IN OUT a int) RETURNS int AS ''",
            "CREATE FUNCTION f() RETURNS TABLE (a int, b) AS ''", "CREATE FUNCTION f(OUT a int, OUT b text) AS ''", "CREATE FUNCTION f() RETURNS project.id%TYPE AS ''",
            "CREATE FUNCTION f() RETURNS ghost AS ''", "CREATE FUNCTION f(a int) RETURNS int AS ''; CREATE FUNCTION f(a text) RETURNS text AS ''", "CREATE FUNCTION f(", "-- CREATE FUNCTION f() RETURNS int AS ''",
        )) {
            val result = assertIs<ViewAnalysis.Columns>(analyzed("SELECT x.a FROM f(1) x", own), own)
            assertEquals(listOf(DerivedColumn("a", null)), result.columns, own)
            assertEquals(listOf("Was die Funktion f zurückgibt, ist im Modell nicht bekannt; Typen unbekannt."), result.hints, own)
            assertEquals("*: Was die Funktion f zurückgibt, ist im Modell nicht bekannt, Spalten unbekannt.", assertIs<ViewAnalysis.Failed>(analyzed("SELECT * FROM f(1) x", own), own).message)
        }
        assertIs<ViewAnalysis.Columns>(analyzed("SELECT x.a FROM dbo.f(1) x", "CREATE FUNCTION dbo.f(@a int) RETURNS TABLE AS RETURN (SELECT 1 AS a)", Database.SQLSERVER)).also { assertTrue("dbo.f" in it.hints.single()) }
    }

    @Test
    fun `a changed function changes the view, a type entered by hand stays where none follows`() {
        val v = view("SELECT x.a FROM f() x", columns = listOf(Column("c", "a", "money", comment = "mine")))
        fun with(own: String, from: Diagram) = ViewColumns.refresh(from.copy(sqlBlocks = listOf(SqlBlock("b", "own", SqlPosition.BEFORE_VIEWS, own))))
        val start = with("", Diagram(listOf(v)))
        assertEquals("money", start.tables.single().columns.single().type)
        val known = with("CREATE FUNCTION f() RETURNS TABLE (a date) AS ''", start)
        assertEquals(Column("c", "a", "date", comment = "mine"), known.tables.single().columns.single())
        assertEquals("text", with("CREATE FUNCTION f() RETURNS TABLE (a text) AS ''", known).tables.single().columns.single().type)
    }

    @Test
    fun `a quote that is not closed yet, before a long script`() {
        val own = "CREATE FUNCTION \"" + "CREATE TABLE a (b int); ".repeat(20_000)
        assertIs<ViewAnalysis.Columns>(analyzed("SELECT x.a, g(1) FROM f() x", own))
    }

    @Test
    fun `a hint of SQL Server is no column alias`() {
        val v = view("SELECT * FROM project p (NOLOCK)")
        val result = ViewColumns.analyze(Diagram(listOf(project, v), database = Database.SQLSERVER), v)
        assertEquals(listOf("id", "name", "created"), assertIs<ViewAnalysis.Columns>(result).columns.map { it.name })
        assertEquals(listOf("a", "name", "created"), derived("SELECT * FROM project p(a)", "").map { it.substringBefore(' ') })
    }

    @Test
    fun `overloads of built-in functions, unused functions without a hint`() {
        val round = "CREATE FUNCTION round(x project) RETURNS text AS ''"
        assertEquals(listOf("r null"), derived("SELECT round(id) AS r FROM project", round))
        assertEquals(listOf("id bigint"), derived("SELECT p.id FROM project p CROSS JOIN generate_series(1, 3) g", ""))
        assertEquals(listOf("b \"Mood\""), derived("SELECT * FROM f() AS t(b \"Mood\")", ""))
    }

    @Test
    fun `a type and a table of the same name`() {
        val status = Table("t9", "status", Bounds(0, 0), schema = "sales", columns = listOf(Column("s1", "code", "integer")))
        fun of(result: String): List<String> {
            val v = view("SELECT * FROM f()")
            val own = SqlBlock("b", "own", SqlPosition.BEFORE_VIEWS, "CREATE TYPE status AS ENUM ('a'); CREATE FUNCTION f() RETURNS SETOF $result AS ''")
            return assertIs<ViewAnalysis.Columns>(ViewColumns.analyze(Diagram(listOf(status, v), sqlBlocks = listOf(own)), v)).columns.map { "${it.name} ${it.type}" }
        }
        assertEquals(listOf("code integer"), of("sales.status"))
        assertEquals(listOf("f status"), of("status"))
    }

    @Test
    fun `results in unusual spellings`() {
        fun returns(result: String, before: String = "") = derived("SELECT * FROM f() x", "$before; CREATE FUNCTION f() RETURNS $result")
        assertEquals(listOf("x double precision"), returns("SETOF double  precision LANGUAGE sql"))
        assertEquals(listOf("x character varying[]"), returns("character varying (20) [] AS ''"))
        assertEquals(listOf("x time without time zone"), returns("time (3) without time zone\nAS ''"))
        assertEquals(listOf("a\" bigint", "b  c text"), returns("TABLE (\"a\"\"\"bigint, \"b  c\"\n text  COLLATE \"C\") AS ''"))
        // the type of the schema that is named; words of the statement as names
        val types = "CREATE TYPE a.addr AS (x int); CREATE TYPE b.addr AS (y text); CREATE TYPE shop.cost AS (z int); CREATE TYPE any_order AS (o int); CREATE TYPE \"order set\" AS (s int)"
        assertEquals(listOf("x int"), returns("a.addr AS ''", types))
        assertEquals(listOf("y text"), returns("SETOF b . addr AS ''", types))
        assertEquals(listOf("z int"), returns("SETOF shop.cost AS ''", types))
        assertEquals(listOf("o int"), returns("any_order AS ''", types))
        assertEquals(listOf("s int"), returns("\"order set\" AS ''", types))
        // a table without a schema before a type of another schema
        assertEquals(listOf("id bigint", "name varchar(64)", "created timestamptz"), returns("project AS ''", "CREATE TYPE x.project AS ENUM ('a')"))
        assertEquals(listOf("m \"Mood\""), derived("SELECT 'a'::\"Mood\" AS m", ""))
        assertIs<ViewAnalysis.Failed>(analyzed("SELECT * FROM generate_series(1, 3) g", "CREATE FUNCTION generate_series(a date) RETURNS SETOF date AS ''"))
    }

    @Test
    fun `half-typed functions with long bodies stay quick`() {
        val body = "SELECT 1; ".repeat(20_000)
        val millis = kotlin.time.measureTime {
            for (own in listOf("RETURNS int \$\$$body\$\$ foo", "RETURNS int A \$\$$body\$\$ LANGUAG sql", "RETURNS TABLE (a int /*$body*/ COLLAT)", "RETURNS /*$body*/ foo", "RETURNS TABLE (a int, b")) {
                analyzed("SELECT x.a FROM f(1) x", "CREATE FUNCTION f(a int) $own")
            }
        }.inWholeMilliseconds
        assertTrue(millis < 3_000, "$millis ms")
    }

    @Test
    fun `names in other letters are found where the database ignores case`() {
        for ((name, written) in listOf("İl" to "il", "ılçe" to "ILÇE", "ΟΔΟΣ" to "οδοσ", "Straße" to "STRAßE")) {
            val table = Table("t9", name, Bounds(0, 0), columns = listOf(Column("c1", "id", "bigint")))
            val v = view("SELECT * FROM `$written`")
            val result = ViewColumns.analyze(Diagram(listOf(table, v), database = Database.MYSQL), v)
            assertEquals(listOf(DerivedColumn("id", "bigint")), assertIs<ViewAnalysis.Columns>(result, name).columns)
        }
    }
}
