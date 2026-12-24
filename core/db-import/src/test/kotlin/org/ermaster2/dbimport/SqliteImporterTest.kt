package org.ermaster2.dbimport

import org.ermaster2.model.Bounds
import org.ermaster2.model.Cardinality
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.ermaster2.sqlite.SqliteDdlGenerator
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SqliteImporterTest {

    private fun withDatabase(sql: String, block: (Connection) -> Unit) =
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            c.createStatement().use { it.executeUpdate(sql) }
            block(c)
        }

    private fun import(sql: String): DbImportResult {
        var result: DbImportResult? = null
        withDatabase(sql) { result = SqliteImporter.import(it) }
        return result!!
    }

    /** The model with ids replaced by names and positions removed, sorted, so that two models can be compared. */
    private fun canonical(d: Diagram): Diagram {
        val tableName = d.tables.associate { it.id to it.name }
        val columnName = d.tables.flatMap { t -> t.columns.map { it.id to "${t.name}.${it.name}" } }.toMap()
        return d.copy(
            tables = d.tables.map { t ->
                t.copy(
                    id = t.name, bounds = Bounds(0, 0),
                    columns = t.columns.map { it.copy(id = columnName.getValue(it.id)) },
                    indexes = t.indexes.map { i ->
                        i.copy(id = "", columns = i.columns.map { it.copy(columnId = it.columnId?.let(columnName::getValue)) })
                    }.sortedBy { it.name },
                    uniqueConstraints = t.uniqueConstraints.map { u -> u.copy(id = "", columnIds = u.columnIds.map(columnName::getValue)) },
                    checkConstraints = t.checkConstraints.map { it.copy(id = "") },
                )
            }.sortedBy { it.name },
            relationships = d.relationships.map { r ->
                r.copy(
                    id = "", parentTableId = tableName.getValue(r.parentTableId), childTableId = tableName.getValue(r.childTableId),
                    columns = r.columns.map { ColumnPair(columnName.getValue(it.childColumnId), columnName.getValue(it.parentColumnId)) },
                )
            }.sortedBy { it.childTableId + it.columns },
        )
    }

    private val model = Diagram(
        database = Database.SQLITE,
        tables = listOf(
            Table(
                "t1", "customer", Bounds(0, 0), comment = "People who buy",
                columns = listOf(
                    Column("c1", "id", "INTEGER", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT, comment = "row id"),
                    Column("c2", "email", "TEXT", notNull = true, unique = true, uniqueName = "customer_email", collation = "NOCASE"),
                    Column("c3", "status", "VARCHAR(16)", default = ColumnDefault.Literal("new"), rawConstraint = "CHECK (status IN ('new', 'old'))"),
                    Column("c4", "created", "DATETIME", notNull = true, default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
                    Column("c5", "score", "REAL", default = ColumnDefault.Expression("0.5")),
                    Column("c6", "Mail Name", "TEXT", comment = "needs quotes, and a comma"),
                ),
                indexes = listOf(
                    Index("i1", "customer_status", columns = listOf(IndexColumn("c3"), IndexColumn("c4", descending = true)), where = "status <> 'old'"),
                    Index("i2", "customer_lower", unique = true, columns = listOf(IndexColumn(null, expression = "lower(\"Mail Name\")"))),
                ),
                checkConstraints = listOf(CheckConstraint("k1", "score_range", "score BETWEEN 0 AND 1"), CheckConstraint("k2", null, "length(email) > 3")),
            ),
            Table(
                "t2", "orders", Bounds(0, 0), strict = true,
                columns = listOf(
                    Column("o1", "id", "INTEGER", notNull = true, primaryKey = true),
                    Column("o2", "customer_id", "INTEGER", notNull = true),
                    Column("o3", "number", "TEXT", notNull = true),
                    Column("o4", "year", "INT", notNull = true),
                    Column("o5", "replaces", "INTEGER"),
                ),
                uniqueConstraints = listOf(UniqueConstraint("u1", "orders_number", listOf("o3", "o4"))),
            ),
            Table(
                "t3", "order_item", Bounds(0, 0), withoutRowid = true, primaryKeyName = "order_item_pk",
                columns = listOf(
                    Column("p1", "order_id", "INTEGER", notNull = true, primaryKey = true),
                    Column("p2", "position", "INTEGER", notNull = true, primaryKey = true),
                    Column("p3", "amount", "NUMERIC"),
                ),
            ),
            Table("t4", "big_customers", Bounds(0, 0), columns = listOf(Column("v1", "id", "INTEGER"), Column("v2", "email", "TEXT")),
                view = ViewDefinition("SELECT id, email\nFROM customer\nWHERE score > 0.9")),
        ),
        relationships = listOf(
            Relationship("r1", "orders_customer", "t1", "t2", listOf(ColumnPair("o2", "c1")), onDelete = ReferentialAction.CASCADE),
            Relationship("r2", null, "t2", "t3", listOf(ColumnPair("p1", "o1")), onUpdate = ReferentialAction.SET_NULL, onDelete = ReferentialAction.RESTRICT),
            Relationship("r3", null, "t2", "t2", listOf(ColumnPair("o5", "o1")), parentCardinality = Cardinality.ZERO_OR_ONE),
        ),
    )

    @Test
    fun `a model written by the SQLite export is read back unchanged`() {
        val sql = SqliteDdlGenerator.generate(model)
        val result = import(sql)
        assertEquals(emptyList(), result.warnings)
        val expected = canonical(model)
        val actual = canonical(result.diagram)
        expected.tables.zip(actual.tables).forEach { (e, a) -> assertEquals(e, a, sql) }
        assertEquals(expected.relationships, actual.relationships)
        assertEquals(expected, actual)
    }

    @Test
    fun `hand-written SQL - comments, column constraints, generated columns, foreign keys without parent column`() {
        val result = import(
            """
            -- not stored
            CREATE TABLE [Group] (
                -- the groups
                gid integer primary key,   -- key
                -- name of the group
                name text not null constraint group_name unique on conflict replace,
                /* block */ code text collate rtrim default ('x' || 'y'),
                twice integer generated always as (gid * 2) stored
            );
            CREATE TABLE member (
                id integer not null,
                gid integer constraint member_group references "Group" on delete set null deferrable initially deferred,
                parent_id integer references member,
                primary key (id)
            );
            CREATE TABLE orphan (id integer primary key, ghost_id integer references ghost (id));
            CREATE TRIGGER t_member AFTER INSERT ON member BEGIN SELECT 1; END;
            CREATE VIEW names (n) AS SELECT name FROM [Group];
            CREATE INDEX member_parent ON member (parent_id);
            """.trimIndent(),
        )
        val d = result.diagram
        val group = d.tables.single { it.name == "Group" }
        assertEquals("the groups", group.comment)
        assertEquals(
            listOf(
                Column("", "gid", "integer", primaryKey = true, comment = "key"),
                Column("", "name", "text", notNull = true, unique = true, uniqueName = "group_name", comment = "name of the group"),
                Column("", "code", "text", collation = "rtrim", default = ColumnDefault.Expression("'x' || 'y'"), comment = "block"),
                Column("", "twice", "integer", rawConstraint = "generated always as (gid * 2) stored"),
            ),
            group.columns.map { it.copy(id = "") },
        )
        val member = d.tables.single { it.name == "member" }
        val toGroup = d.relationships.single { it.parentTableId == group.id }
        assertEquals("member_group", toGroup.name)
        assertEquals(ReferentialAction.SET_NULL, toGroup.onDelete)
        assertEquals(Cardinality.ZERO_OR_ONE, toGroup.parentCardinality)
        val self = d.relationships.single { it.parentTableId == member.id }
        assertEquals(listOf(ColumnPair(member.columns[2].id, member.columns[0].id)), self.columns)
        assertEquals("SELECT name FROM [Group]", d.tables.single { it.name == "names" }.view!!.sql)
        assertEquals(listOf(IndexColumn(member.columns[2].id)), member.indexes.single().columns)
        assertEquals(
            listOf(
                "Fremdschlüssel von „orphan“ auf „ghost“ nicht übernommen: Tabelle gibt es nicht.",
                "View „names“: Die Spaltenliste hinter dem Namen wird nicht übernommen; die Spalten heißen wie in der Abfrage.",
                "1 Trigger nicht übernommen (ERMaster2 bildet keine Trigger ab): t_member",
            ).sorted(),
            result.warnings.sorted(),
        )
    }

    @Test
    fun `virtual tables are left out with a note, their internal tables silently`() {
        val result = import("CREATE VIRTUAL TABLE docs USING fts5(title, body); CREATE TABLE plain (id INTEGER PRIMARY KEY);")
        assertEquals(listOf("plain"), result.diagram.tables.map { it.name })
        assertEquals(listOf("Virtuelle Tabelle „docs“ wird nicht übernommen (ERMaster2 bildet nur normale Tabellen ab)."), result.warnings)
    }

    @Test
    fun `a file that is no SQLite database is refused, a database file is opened read-only`() {
        val dir = Files.createTempDirectory("sqlite-import")
        val text = dir.resolve("notes.db").also { Files.writeString(it, "just text, no database at all") }
        assertEquals("„notes.db“ ist keine SQLite-Datenbank.", assertFailsWith<IllegalArgumentException> { SqliteImporter.import(text, org.sqlite.JDBC()) }.message)

        val file = dir.resolve("shop.sqlite")
        DriverManager.getConnection("jdbc:sqlite:$file").use { c -> c.createStatement().use { it.executeUpdate("CREATE TABLE item (id INTEGER PRIMARY KEY)") } }
        val before = Files.readAllBytes(file)
        assertEquals(listOf("item"), SqliteImporter.import(file, org.sqlite.JDBC()).diagram.tables.map { it.name })
        assertTrue(before.contentEquals(Files.readAllBytes(file)))
        dir.toFile().deleteRecursively()
    }

    @Test
    @DisabledOnOs(OS.WINDOWS, disabledReason = "Windows allows no question mark in file names")
    fun `a file name cannot add options to the connection`() {
        val dir = Files.createTempDirectory("sqlite-import")
        try {
            val file = dir.resolve("shop.db?enable_load_extension=true")
            DriverManager.getConnection("jdbc:sqlite:${dir.resolve("shop.db")}").use { c -> c.createStatement().use { it.executeUpdate("CREATE TABLE item (id INTEGER)") } }
            Files.copy(dir.resolve("shop.db"), file)
            val message = assertFailsWith<IllegalArgumentException> { SqliteImporter.import(file, org.sqlite.JDBC()) }.message
            assertEquals("„$file“: Im Pfad darf kein „?“ vorkommen. Bitte die Datei umbenennen oder verschieben.", message)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
