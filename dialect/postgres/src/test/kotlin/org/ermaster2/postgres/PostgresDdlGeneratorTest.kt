package org.ermaster2.postgres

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
    fun `Bezeichner werden nur bei Bedarf gequotet`() {
        assertEquals("task", PostgresDdlGenerator.quoteIdentifier("task"))
        assertEquals("\"Task\"", PostgresDdlGenerator.quoteIdentifier("Task"))
        assertEquals("\"a\"\"b\"", PostgresDdlGenerator.quoteIdentifier("a\"b"))
        assertEquals("\"order\"", PostgresDdlGenerator.quoteIdentifier("order"))
        assertEquals("\"user\"", PostgresDdlGenerator.quoteIdentifier("user"))
        assertEquals("name", PostgresDdlGenerator.quoteIdentifier("name"))
    }

    @Test
    fun `vollständige Tabelle mit Constraints, Fremdschlüssel, Indizes und Kommentaren`() {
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


            /* Fremdschlüssel */

            ALTER TABLE "Work".task
            	ADD CONSTRAINT task_project_fk FOREIGN KEY (project_id)
            	REFERENCES project (id)
            	ON UPDATE CASCADE
            	ON DELETE SET NULL
            ;


            /* Indizes */

            CREATE INDEX project_tags_idx ON project USING gin (tags);
            CREATE UNIQUE INDEX project_order_idx ON project ("order" DESC, name);

            /* Kommentare */

            COMMENT ON TABLE project IS 'Projekte';
            COMMENT ON COLUMN project.name IS 'Anzeigename';
            COMMENT ON INDEX project_tags_idx IS 'Suche nach Tags';

        """.trimIndent()
        assertEquals(expected.trimEnd(), PostgresDdlGenerator.generate(diagram).trimEnd())
    }

    @Test
    fun `serial als Identity und DROP vorab`() {
        val sql = PostgresDdlGenerator.generate(diagram, DdlOptions(dropTables = true, serialAsIdentity = true))
        assertTrue("\tid bigint GENERATED BY DEFAULT AS IDENTITY NOT NULL," in sql)
        assertFalse("bigserial" in sql)
        // Kindtabelle zuerst löschen (umgekehrte Reihenfolge)
        assertTrue(sql.startsWith("/* Tabellen löschen */\n\nDROP TABLE IF EXISTS \"Work\".task CASCADE;\nDROP TABLE IF EXISTS project CASCADE;\n"))
    }

    @Test
    fun `Optionen lassen Abschnitte weg und kaputte Bezüge werden übersprungen`() {
        val broken = diagram.copy(relationships = listOf(fk, fk.copy(id = "r2", parentTableId = "fehlt")))
        val sql = PostgresDdlGenerator.generate(broken, DdlOptions(foreignKeys = false, indexes = false, comments = false))
        assertFalse("FOREIGN KEY" in sql || "INDEX" in sql || "COMMENT" in sql)
        assertEquals(1, Regex("FOREIGN KEY").findAll(PostgresDdlGenerator.generate(broken)).count())
    }

    @Test
    fun `Identity-Spalte`() {
        val t = Table("t", "x", Bounds(0, 0), columns = listOf(Column("c", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.ALWAYS)))
        assertTrue("\tid bigint GENERATED ALWAYS AS IDENTITY NOT NULL," in PostgresDdlGenerator.generate(Diagram(tables = listOf(t))))
    }

    @Test
    fun `moderne Index- und Constraint-Features`() {
        val sql = PostgresDdlGenerator.generate(Diagram(tables = listOf(featureTable)))
        assertTrue("\tCONSTRAINT doc_title_uq UNIQUE NULLS NOT DISTINCT (title, version) DEFERRABLE INITIALLY DEFERRED," in sql, sql)
        assertTrue("\tCONSTRAINT doc_version_positive CHECK (version > 0)" in sql, sql)
        assertTrue("CREATE INDEX doc_data_idx ON doc USING gin (data jsonb_path_ops);" in sql, sql)
        assertTrue(
            "CREATE UNIQUE INDEX doc_title_lower_idx ON doc ((lower(title)), version DESC) INCLUDE (data) NULLS NOT DISTINCT WHERE NOT deleted;" in sql, sql,
        )
    }
}

/** Tabelle mit allen strukturierten Index- und Constraint-Features; auch für den Datenbanktest. */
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
