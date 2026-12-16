package org.ermaster2.postgres

import org.ermaster2.dialect.DdlOptions
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PostgresDdlGeneratorTest {

    private val parent = Table(
        "t1", "project", Bounds(0, 0), comment = "Projekte",
        columns = listOf(
            Column("p1", "id", "bigserial", notNull = true, primaryKey = true),
            Column("p2", "name", "varchar(64)", notNull = true, unique = true, uniqueName = "project_name_uq", comment = "Anzeigename"),
            Column("p3", "order", "int", default = ColumnDefault.Expression("0")),
            Column("p4", "status", "text", default = ColumnDefault.Literal("it's new")),
            Column("p5", "tags", "text[]"),
        ),
        primaryKeyName = "project_pk",
        indexes = listOf(
            Index("i1", "project_tags_idx", method = "gin", columns = listOf(IndexColumn("p5")), comment = "Suche nach Tags"),
            Index("i2", "project_order_idx", unique = true, method = "btree", columns = listOf(IndexColumn("p3", descending = true), IndexColumn("p2"))),
        ),
    )
    private val child = Table(
        "t2", "task", Bounds(0, 0), schema = "Work",
        columns = listOf(
            Column("c1", "id", "bigserial", notNull = true, primaryKey = true),
            Column("c2", "project_id", "bigint", notNull = true),
            Column("c3", "number", "int", notNull = true, rawConstraint = "CHECK (number > 0)"),
        ),
        uniqueConstraints = listOf(UniqueConstraint("u1", null, listOf("c2", "c3"))),
        rawConstraints = listOf("CONSTRAINT task_number_deferred UNIQUE (project_id, number) DEFERRABLE"),
        rawOptions = "WITH (fillfactor = 90)",
    )
    private val fk = Relationship(
        "r1", name = "task_project_fk", parentTableId = "t1", childTableId = "t2",
        columns = listOf(ColumnPair("c2", "p1")), onUpdate = ReferentialAction.CASCADE, onDelete = ReferentialAction.SET_NULL,
    )
    private val diagram = Diagram(tables = listOf(child, parent), relationships = listOf(fk))

    @Test
    fun `identifiers are quoted only when needed`() {
        assertEquals("task", PostgresDdlGenerator.quoteIdentifier("task"))
        assertEquals("\"Task\"", PostgresDdlGenerator.quoteIdentifier("Task"))
        assertEquals("\"a\"\"b\"", PostgresDdlGenerator.quoteIdentifier("a\"b"))
        assertEquals("\"order\"", PostgresDdlGenerator.quoteIdentifier("order"))
        assertEquals("\"user\"", PostgresDdlGenerator.quoteIdentifier("user"))
        assertEquals("name", PostgresDdlGenerator.quoteIdentifier("name"))
    }

    @Test
    fun `complete table with constraints, foreign keys, indexes and comments`() {
        val expected = """
            /* Schemas */

            CREATE SCHEMA IF NOT EXISTS "Work";

            /* Tabellen */

            CREATE TABLE project
            (
            	id bigserial NOT NULL,
            	name varchar(64) NOT NULL CONSTRAINT project_name_uq UNIQUE,
            	"order" int DEFAULT 0,
            	status text DEFAULT 'it''s new',
            	tags text[],
            	CONSTRAINT project_pk PRIMARY KEY (id)
            );

            CREATE TABLE "Work".task
            (
            	id bigserial NOT NULL,
            	project_id bigint NOT NULL,
            	number int NOT NULL CHECK (number > 0),
            	PRIMARY KEY (id),
            	UNIQUE (project_id, number),
            	CONSTRAINT task_number_deferred UNIQUE (project_id, number) DEFERRABLE
            ) WITH (fillfactor = 90);


            /* Indizes */

            CREATE INDEX project_tags_idx ON project USING gin (tags);
            CREATE UNIQUE INDEX project_order_idx ON project ("order" DESC, name);

            /* Fremdschlüssel */

            ALTER TABLE "Work".task
            	ADD CONSTRAINT task_project_fk FOREIGN KEY (project_id)
            	REFERENCES project (id)
            	ON UPDATE CASCADE
            	ON DELETE SET NULL
            ;


            /* Kommentare */

            COMMENT ON TABLE project IS 'Projekte';
            COMMENT ON COLUMN project.name IS 'Anzeigename';
            COMMENT ON INDEX project_tags_idx IS 'Suche nach Tags';

        """.trimIndent()
        assertEquals(expected.trimEnd(), PostgresDdlGenerator.generate(diagram).trimEnd())
    }

    @Test
    fun `serial as identity and DROP first`() {
        val sql = PostgresDdlGenerator.generate(diagram, DdlOptions(dropTables = true, serialAsIdentity = true))
        assertTrue("\tid bigint GENERATED BY DEFAULT AS IDENTITY NOT NULL," in sql)
        assertFalse("bigserial" in sql)
        // drop the child table first (reverse order)
        assertTrue(sql.startsWith("/* Tabellen löschen */\n\nDROP TABLE IF EXISTS \"Work\".task CASCADE;\nDROP TABLE IF EXISTS project CASCADE;\n"))
    }

    @Test
    fun `options omit sections and broken references are skipped`() {
        val broken = diagram.copy(relationships = listOf(fk, fk.copy(id = "r2", parentTableId = "fehlt")))
        val sql = PostgresDdlGenerator.generate(broken, DdlOptions(foreignKeys = false, indexes = false, comments = false))
        assertFalse("FOREIGN KEY" in sql || "INDEX" in sql || "COMMENT" in sql)
        assertEquals(1, Regex("FOREIGN KEY").findAll(PostgresDdlGenerator.generate(broken)).count())
    }

    @Test
    fun `identity column`() {
        val t = Table("t", "x", Bounds(0, 0), columns = listOf(Column("c", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.ALWAYS)))
        assertTrue("\tid bigint GENERATED ALWAYS AS IDENTITY NOT NULL," in PostgresDdlGenerator.generate(Diagram(tables = listOf(t))))
    }

    @Test
    fun `modern index and constraint features`() {
        val sql = PostgresDdlGenerator.generate(Diagram(tables = listOf(featureTable)))
        assertTrue("\tCONSTRAINT doc_title_uq UNIQUE NULLS NOT DISTINCT (title, version) DEFERRABLE INITIALLY DEFERRED," in sql, sql)
        assertTrue("\tCONSTRAINT doc_version_positive CHECK (version > 0)" in sql, sql)
        assertTrue("CREATE INDEX doc_data_idx ON doc USING gin (data jsonb_path_ops);" in sql, sql)
        assertTrue(
            "CREATE UNIQUE INDEX doc_title_lower_idx ON doc ((lower(title)), version DESC) INCLUDE (data) NULLS NOT DISTINCT WHERE NOT deleted;" in sql, sql,
        )
    }

    @Test
    fun `views come after the foreign keys in diagram order, with drops and comments`() {
        val sql = PostgresDdlGenerator.generate(viewDiagram, DdlOptions(dropTables = true))
        assertTrue(
            "DROP VIEW IF EXISTS draft CASCADE;\nDROP MATERIALIZED VIEW IF EXISTS busy_accounts CASCADE;\nDROP VIEW IF EXISTS account_invoices CASCADE;\nDROP TABLE IF EXISTS invoice CASCADE;" in sql,
            sql,
        )
        assertTrue(
            """
            /* Views */

            CREATE VIEW account_invoices AS
            SELECT a.email, count(i.id) AS invoices
            FROM account a
            LEFT JOIN invoice i ON i.account_email = a.email
            GROUP BY a.email;

            CREATE MATERIALIZED VIEW busy_accounts AS
            SELECT email FROM account_invoices WHERE invoices > 10;

            /* View draft: keine Abfrage, übersprungen */
            """.trimIndent() in sql,
            sql,
        )
        assertTrue(sql.indexOf("/* Fremdschlüssel */") < sql.indexOf("/* Views */"))
        assertTrue("COMMENT ON VIEW account_invoices IS 'Rechnungen je Konto';" in sql, sql)
        assertTrue("COMMENT ON MATERIALIZED VIEW busy_accounts IS 'Konten mit vielen Rechnungen';" in sql, sql)
        assertTrue("COMMENT ON COLUMN busy_accounts.email IS 'Konto';" in sql, sql)
        assertFalse("CREATE TABLE account_invoices" in sql)
    }

    @Test
    fun `foreign keys may reference unique columns, constraints and indexes`() {
        val sql = PostgresDdlGenerator.generate(uniqueTargetDiagram)
        assertTrue("\tADD FOREIGN KEY (tenant, account_number)\n\tREFERENCES account (tenant, number)\n;" in sql, sql)
        assertTrue("\tADD FOREIGN KEY (account_code)\n\tREFERENCES account (code)\n;" in sql, sql)
    }
}

/** Table with all structured index and constraint features; also used by the database test. */
internal val featureTable = Table(
    "t9", "doc", Bounds(0, 0),
    columns = listOf(
        Column("d1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.BY_DEFAULT),
        Column("d2", "title", "text", notNull = true),
        Column("d3", "version", "int", notNull = true),
        Column("d4", "data", "jsonb"),
        Column("d5", "deleted", "boolean", notNull = true, default = ColumnDefault.Expression("false")),
    ),
    uniqueConstraints = listOf(UniqueConstraint("u9", "doc_title_uq", listOf("d2", "d3"), nullsNotDistinct = true, deferrable = true, initiallyDeferred = true)),
    checkConstraints = listOf(CheckConstraint("k9", "doc_version_positive", "version > 0")),
    indexes = listOf(
        Index("i9", "doc_data_idx", method = "gin", columns = listOf(IndexColumn("d4", operatorClass = "jsonb_path_ops"))),
        Index(
            "i10", "doc_title_lower_idx", unique = true,
            columns = listOf(IndexColumn(null, expression = "lower(title)"), IndexColumn("d3", descending = true)),
            includeColumnIds = listOf("d4"), where = "NOT deleted", nullsNotDistinct = true,
        ),
    ),
)

/**
 * Foreign keys whose target is not the primary key: a unique column, a multi-column unique constraint
 * and a unique index (relationships over existing columns); also used by the database test.
 */
internal val uniqueTargetDiagram = Diagram(
    tables = listOf(
        Table(
            "a", "account", Bounds(0, 0),
            columns = listOf(
                Column("a1", "id", "bigint", notNull = true, primaryKey = true),
                Column("a2", "email", "text", notNull = true, unique = true),
                Column("a3", "tenant", "integer", notNull = true),
                Column("a4", "number", "varchar(20)", notNull = true),
                Column("a5", "code", "text"),
            ),
            uniqueConstraints = listOf(UniqueConstraint("u1", "account_tenant_number_uq", listOf("a3", "a4"))),
            indexes = listOf(Index("i1", "account_code_idx", unique = true, columns = listOf(IndexColumn("a5")))),
        ),
        Table(
            "b", "invoice", Bounds(300, 0),
            columns = listOf(
                Column("b1", "id", "bigint", notNull = true, primaryKey = true),
                Column("b2", "account_email", "text"),
                Column("b3", "tenant", "integer", notNull = true),
                Column("b4", "account_number", "varchar(20)"),
                Column("b5", "account_code", "text"),
            ),
        ),
    ),
    relationships = listOf(
        Relationship("r1", parentTableId = "a", childTableId = "b", columns = listOf(ColumnPair("b2", "a2")), ownsColumns = false),
        Relationship("r2", parentTableId = "a", childTableId = "b", columns = listOf(ColumnPair("b3", "a3"), ColumnPair("b4", "a4")), ownsColumns = false),
        Relationship("r3", parentTableId = "a", childTableId = "b", columns = listOf(ColumnPair("b5", "a5")), ownsColumns = false),
    ),
)

/**
 * Views on [uniqueTargetDiagram]: a plain view with comments, a materialized view on top of it
 * (diagram order matters) and a view without a query; also used by the database test.
 */
internal val viewDiagram = uniqueTargetDiagram.copy(
    tables = uniqueTargetDiagram.tables + listOf(
        Table(
            "v1", "account_invoices", Bounds(0, 300), comment = "Rechnungen je Konto",
            columns = listOf(Column("v1a", "email", "text", comment = "Konto"), Column("v1b", "invoices", "bigint")),
            view = ViewDefinition("SELECT a.email, count(i.id) AS invoices\nFROM account a\nLEFT JOIN invoice i ON i.account_email = a.email\nGROUP BY a.email;\n"),
        ),
        Table(
            "v2", "busy_accounts", Bounds(300, 300), comment = "Konten mit vielen Rechnungen",
            columns = listOf(Column("v2a", "email", "text", comment = "Konto")),
            view = ViewDefinition("SELECT email FROM account_invoices WHERE invoices > 10", materialized = true),
        ),
        Table("v3", "draft", Bounds(600, 300), view = ViewDefinition("")),
    ),
)

/** Views with typical queries, for comparing derived columns with what PostgreSQL makes of them. */
internal val derivedColumnsDiagram = viewDiagram.copy(
    tables = viewDiagram.tables.filter { it.view?.sql?.isNotBlank() ?: true } + listOf(
        Table("v4", "invoice_overview", Bounds(0, 600), view = ViewDefinition(
            """
            WITH per_account (email, total) AS (SELECT account_email, count(*) FROM invoice GROUP BY account_email)
            SELECT i.*, a.number AS "Account Number", p.total, upper(a.code), a.tenant::text AS tenant_text,
                   max(a.number), coalesce(a.code, '-') AS code, 'x' AS label, 1 AS one, 2.5 AS half, now() AS at,
                   i.id + 1 AS next_id
            FROM invoice i
            JOIN account a ON a.email = i.account_email
            LEFT JOIN per_account p ON p.email = a.email
            GROUP BY i.id, a.number, p.total, a.code, a.tenant
            """.trimIndent(),
        )),
        Table("v5", "emails", Bounds(300, 600), view = ViewDefinition(
            "SELECT s.mail FROM (SELECT email AS mail FROM account UNION SELECT account_email FROM invoice) s",
        )),
        Table("v6", "busy_star", Bounds(600, 600), view = ViewDefinition("SELECT * FROM busy_accounts b")),
    ),
)
