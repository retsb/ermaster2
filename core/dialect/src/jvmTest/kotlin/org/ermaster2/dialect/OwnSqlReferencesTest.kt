package org.ermaster2.dialect

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.SqlPosition.AT_END
import org.ermaster2.model.SqlPosition.BEFORE_TABLES
import org.ermaster2.model.SqlPosition.BEFORE_VIEWS
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnSqlReferencesTest {

    private fun model(database: Database, vararg blocks: Pair<SqlPosition, String>) = Diagram(
        database = database,
        tables = listOf(
            Table("t", "ticket", Bounds(0, 0), columns = listOf(Column("c", "id", "int"))), Table("a", "audit", Bounds(0, 0), schema = "log", columns = listOf(Column("d", "id", "int"))),
            Table("v", "open_ticket", Bounds(0, 0), view = ViewDefinition("SELECT id FROM ticket")),
        ),
        sqlBlocks = blocks.mapIndexed { i, (position, sql) -> SqlBlock("s$i", "s", position, sql) },
    )

    /** Names not in the model; `>` in front: created too late. */
    private fun found(sql: String, position: SqlPosition = AT_END, database: Database = Database.POSTGRESQL): List<String> =
        OwnSqlReferences.check(model(database, position to sql)).map { (_, f) -> (if (f.table == null) "" else ">") + f.name }

    @Test
    fun `missing tables are found where only a table can stand`() {
        assertEquals(listOf("tikcet"), found("CREATE TRIGGER x BEFORE INSERT OR UPDATE OF a, b ON tikcet FOR EACH ROW EXECUTE FUNCTION f();"))
        assertEquals(listOf("public.x"), found("create policy p on public.x using (true)"))
        assertEquals(listOf("x"), found("ALTER TABLE ONLY x ENABLE ROW LEVEL SECURITY"))
        assertEquals(listOf("x", "log.y"), found("GRANT SELECT (id, name), UPDATE ON TABLE ticket, x, log.y TO app;"))
        assertEquals(listOf("x"), found("REVOKE GRANT OPTION FOR ALL PRIVILEGES ON x FROM app"))
        assertEquals(listOf("My Table"), found("CREATE FUNCTION f() RETURNS SETOF \"My Table\" LANGUAGE sql AS $$ SELECT 1 $$"))
        assertEquals(listOf("x"), found("CREATE TABLE y (a int REFERENCES x (id), b int REFERENCES y)"))
        assertEquals(listOf("x"), found("CREATE TRIGGER t AFTER INSERT ON [dbo].[x] AS SELECT 1", database = Database.SQLSERVER).map { it.removePrefix("dbo.") })
        assertEquals(listOf("x"), found("CREATE FUNCTION f(r x%ROWTYPE) RETURN number IS CURSOR c IS SELECT 1 FROM dual; l c%ROWTYPE; BEGIN RETURN 1; END;", database = Database.ORACLE))
        assertEquals(listOf("x"), found("CREATE DEFINER=`root`@`%` TRIGGER t BEFORE INSERT ON `x` FOR EACH ROW SET NEW.a = 1", database = Database.MYSQL))
    }

    @Test
    fun `what is no table, exists or belongs to somebody else gives no warning`() {
        val fine = listOf(
            "CREATE TRIGGER x AFTER INSERT ON Ticket EXECUTE FUNCTION f()", "GRANT SELECT ON log.audit, public.ticket, open_ticket TO app",
            "GRANT SELECT ON audit TO app", "GRANT EXECUTE ON FUNCTION f TO app; GRANT USAGE ON SCHEMA log TO app; GRANT admin TO app",
            "GRANT SELECT ON ALL TABLES IN SCHEMA log, meta, work TO app; GRANT ALL ON SEQUENCE s TO app; GRANT ALL ON DATABASE d TO app; GRANT REFERENCES ON ticket TO app",
            "CREATE FUNCTION f() RETURNS SETOF record AS ''; CREATE FUNCTION g() RETURNS SETOF timestamp with time zone AS ''; CREATE FUNCTION h() RETURNS SETOF double precision AS ''",
            "ALTER DEFAULT PRIVILEGES IN SCHEMA public\n  GRANT SELECT ON TABLES TO app; GRANT ALL ON ticket_id_seq TO app", "ALTER TABLE ticket RENAME TO b; GRANT SELECT ON b TO app",
            "CREATE FUNCTION f() RETURNS SETOF geometry AS ''; CREATE FUNCTION g() RETURNS SETOF name AS ''", "CREATE SEQUENCE no; GRANT SELECT ON no TO app", "GRANT SELECT ON billing.invoice TO app", "GRANT SELECT ON pg_catalog.pg_class, pg_stat_activity TO app",
            "-- ALTER TABLE x\nCOMMENT ON TABLE ticket IS 'GRANT SELECT ON x TO y'; ALTER TABLE IF EXISTS x ADD a int",
            "CREATE FUNCTION f() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN CREATE TABLE a (b int REFERENCES x); SELECT 1 FROM y; END $$",
        )
        fine.forEach { assertEquals(emptyList(), found(it), it) }
        assertEquals(emptyList(), found("CREATE TRIGGER t AFTER LOGON ON DATABASE BEGIN NULL; END;", database = Database.ORACLE))
        assertEquals(emptyList(), found("GRANT SELECT ON shop.* TO app; GRANT SELECT ON other.x TO app", database = Database.MYSQL))
        assertEquals(emptyList(), found("GRANT EXECUTE ON dbo.f TO app; GRANT CONTROL ON SCHEMA::log TO app; GRANT SELECT ON OBJECT::dbo.ticket TO app", database = Database.SQLSERVER))
        assertEquals(emptyList(), found("CREATE TRIGGER t AFTER STARTUP ON PLUGGABLE DATABASE BEGIN NULL; END;", database = Database.ORACLE))
        assertEquals(emptyList(), found("DECLARE TYPE t_cur IS REF CURSOR; c t_cur; r c%ROWTYPE; BEGIN NULL; END;", database = Database.ORACLE))
        assertEquals(emptyList(), found("GRANT REFERENCES TO app", database = Database.SQLSERVER))
        assertEquals(listOf("x", "y"), found("GRANT SELECT ON x TO app\nGRANT SELECT ON y TO app", database = Database.SQLSERVER))
        assertEquals(emptyList(), found("DECLARE r user_tables%ROWTYPE; s session_privs%ROWTYPE; BEGIN NULL; END;", database = Database.ORACLE))
        assertEquals(emptyList(), found("GRANT SELECT ON spatial_ref_sys TO app; SELECT 1 AS a INTO y; GRANT SELECT ON y TO app"))
        assertEquals(emptyList(), OwnSqlReferences.check(model(Database.ORACLE, AT_END to "CREATE PACKAGE p IS CURSOR c IS SELECT 1 FROM dual; END;", AT_END to "CREATE PACKAGE BODY p IS r c%ROWTYPE; END;")))
        // another block creates it
        assertEquals(emptyList(), OwnSqlReferences.check(model(Database.POSTGRESQL, BEFORE_TABLES to "CREATE UNLOGGED TABLE cache (a int)", AT_END to "GRANT SELECT ON cache TO app")))
    }

    @Test
    fun `a table or view created only behind the block is reported`() {
        val trigger = "CREATE TRIGGER x AFTER INSERT ON ticket EXECUTE FUNCTION f()"
        assertEquals(listOf(">ticket"), found(trigger, BEFORE_TABLES))
        assertEquals(emptyList(), found(trigger, BEFORE_VIEWS))
        assertEquals(listOf(">open_ticket"), found("GRANT SELECT ON ticket, open_ticket TO app", BEFORE_VIEWS))
        assertEquals(emptyList(), found("CREATE FUNCTION f(r ticket%ROWTYPE) RETURN number IS BEGIN RETURN 1; END;", BEFORE_TABLES, Database.ORACLE))
        assertEquals(
            listOf("Eigenes SQL „s“: Tabelle „x“ gibt es im Modell nicht", "Eigenes SQL „s“: Tabelle „ticket“ wird erst danach angelegt (Position im Export ändern)"),
            ModelCheck.check(model(Database.POSTGRESQL, AT_END to "ALTER TABLE x ENABLE ROW LEVEL SECURITY", BEFORE_TABLES to trigger)).filter { it.elementId.startsWith("s") }.map { it.message },
        )
    }
}
