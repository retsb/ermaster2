package org.ermaster2.sqlite

import org.ermaster2.erm.MigrationCases
import org.ermaster2.erm.MigrationCheck
import org.ermaster2.erm.MigrationSamples
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.ermaster2.model.ViewDefinition
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.sqlite.SQLiteConnection
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** Creates the old schema in SQLite, runs the migration, also the parts that are commented out, and compares with the new schema created from scratch. */
class SqliteMigrationTest {
    private val samples = MigrationSamples(Database.SQLITE, bigint = "integer", identity = Identity.AUTOINCREMENT, schemas = false)

    private fun <T> db(block: (Connection) -> T): T = DriverManager.getConnection("jdbc:sqlite::memory:").use(block)

    private fun Connection.script(sql: String) {
        (this as SQLiteConnection).database._exec(sql)
    }

    private fun Connection.lines(sql: String): List<String> =
        createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString("|") { rs.getString(it) ?: "null" }) } } }

    private fun Connection.clear() {
        runCatching { script("ROLLBACK") }
        script("PRAGMA foreign_keys = OFF")
        lines("SELECT type || ' \"' || replace(name, '\"', '\"\"') || '\"' FROM sqlite_schema WHERE type IN ('view', 'table') AND name NOT LIKE 'sqlite_%' ORDER BY type DESC").forEach { script("DROP $it") }
    }

    private fun check(c: Connection) = MigrationCheck(
        // a foreign key to columns without a key and a view over something missing are errors only here
        create = { c.clear(); c.script(SqliteDdlGenerator.generate(it)); c.lines("PRAGMA foreign_key_check"); c.lines("SELECT name FROM sqlite_schema WHERE type = 'view'").forEach { v -> c.lines("SELECT * FROM \"$v\"") } },
        run = { sql ->
            c.script(sql)
            assertEquals(emptyList(), c.lines("SELECT name FROM sqlite_schema WHERE name GLOB 'migration_old_[0-9]*'"))
        },
        catalog = { catalog(c) },
        generate = SqliteMigration::generate,
    )

    /** SQLite keeps the text of its objects; quotes, blanks, comments and the order of the constraints do not count. */
    private fun catalog(c: Connection): List<String> {
        fun plain(sql: String) = sql.replace(Regex("(?m)(\\s|^)--.*$"), " ").replace(Regex("\"([\\p{L}_][\\p{L}\\p{N}_]*)\""), "$1").replace(Regex("\\s+"), " ").replace(Regex(" ?([(),]) ?"), "$1").trim()
        return c.lines("SELECT type, tbl_name, name FROM sqlite_schema WHERE name NOT LIKE 'sqlite_%'").sorted().flatMap { line ->
            val (type, table, name) = line.split("|")
            val sql = plain(c.lines("SELECT sql FROM sqlite_schema WHERE type = '$type' AND name = '${name.replace("'", "''")}'").single().let { text -> text.lines().joinToString("\n") })
            if (type != "table") return@flatMap listOf("$type|$table|$name|$sql")
            c.lines("SELECT cid, name, type, \"notnull\", dflt_value, pk, hidden FROM pragma_table_xinfo('${name.replace("'", "''")}')").map { "column||$name|$it" } + "table|$name|" + sql.substringAfter("(").toList().sorted().joinToString("")
        }.sorted()
    }

    @Test
    fun `every kind of change`() = db { c ->
        check(c).check(samples.before, samples.after)
        check(c).check(samples.after, samples.before)
        Unit
    }

    @Test
    fun `single changes`() = db { check(it).pairs(samples) }

    @Test
    fun `rows survive`() = db { c -> samples.rows.forEach { check(c).rows(it) { sql -> c.lines(sql) } } }

    @TestFactory
    fun `random changes of the corpus`(): List<DynamicTest> = TestCorpus.filesFor(Database.SQLITE).map { file ->
        DynamicTest.dynamicTest(TestCorpus.label(file)) {
            db { c ->
                val model = TestCorpus.loadFor(file, Database.SQLITE)
                val failures = (1..MigrationCheck.SEEDS).flatMap { seed -> check(c).random(samples, TestCorpus.label(file), if (seed % 2 == 0) MigrationCases.withAppIds(model) else model, seed).second } +
                    (1..maxOf(1, MigrationCheck.SEEDS / 3)).mapNotNull { seed -> try { check(c).chain(samples, model, seed); null } catch (e: Throwable) { "chain $seed: ${e.message}" } }
                if (failures.isNotEmpty()) fail(failures.joinToString("\n\n"))
            }
        }
    }

    // ------------------------------------------------------------ What only SQLite has

    private fun table(name: String, vararg columns: Column, edit: (Table) -> Table = { it }) = edit(Table(name, name, Bounds(0, 0), columns = columns.toList()))
    private fun model(vararg tables: Table, edit: (Diagram) -> Diagram = { it }) = edit(Diagram(database = Database.SQLITE, tables = tables.toList()))
    private fun column(name: String, type: String = "text") = Column(name, name, type)
    private val id = column("id", "integer").copy(notNull = true, primaryKey = true)

    /** The rows of `t` after the script as generated. */
    private fun Connection.migrate(before: Diagram, after: Diagram, vararg rows: String): String {
        clear()
        script(SqliteDdlGenerator.generate(before))
        rows.forEach { script(it) }
        return SqliteMigration.generate(before, after).also { script(it) }
    }

    @Test
    fun `values that would change stay in a column of their own`() = db { c ->
        val script = c.migrate(model(table("t", id, column("zip"), column("gone"))), model(table("t", id, column("zip", "integer").copy(notNull = true))), "INSERT INTO t VALUES (1, '007', 'x')")
        assertEquals(listOf("1|7|x|007"), c.lines("SELECT id, zip, gone, migration_old_zip FROM t"))
        assertContains(script, "-- ALTER TABLE t DROP COLUMN migration_old_zip;")
        c.migrate(model(table("t", id, column("n", "integer"))), model(table("t", id, column("n", "integer").copy(rawConstraint = "AS (id * 2)"))), "INSERT INTO t VALUES (1, 5)")
        assertEquals(listOf("1|2|5"), c.lines("SELECT id, n, migration_old_n FROM t"))
    }

    @Test
    fun `a name taken over leaves the old values where they are`() = db { c ->
        c.migrate(model(table("t", id, column("a"), column("b"))), model(table("t", id, column("a").copy(name = "b"))), "INSERT INTO t VALUES (1, 'a', 'b')")
        assertEquals(listOf("1|a|b"), c.lines("SELECT id, b, migration_old_b FROM t"))
        c.migrate(model(table("t", id), table("u", id)), model(table("t", id).copy(name = "u")), "INSERT INTO t VALUES (1)", "INSERT INTO u VALUES (2)")
        assertEquals(listOf("1"), c.lines("SELECT id FROM u"))
        assertEquals(1, c.lines("SELECT name FROM sqlite_schema WHERE name GLOB 'migration_old_u_*'").size)
    }

    private val parent = table("t", id, column("a"))
    private fun family(parent: Table) = model(parent, table("k", id, column("t_id", "integer"))) { d -> d.copy(relationships = listOf(Relationship("r", null, "t", "k", listOf(ColumnPair("t_id", "id")), onDelete = ReferentialAction.CASCADE))) }
    private val rows = arrayOf("INSERT INTO t VALUES (1, NULL)", "INSERT INTO k VALUES (1, 1)")
    private val required = parent.copy(columns = listOf(id, column("a").copy(notNull = true)))

    /** Runs statement by statement and goes on after an error, as `sqlite3` without `-bail` does. */
    private fun Connection.stubborn(script: String): List<String> = script.replace(Regex("(?m)^--.*$|/\\*(?s:.*?)\\*/"), "").split(Regex(";\\s*\n")).filter { it.isNotBlank() }.mapNotNull { sql -> try { script(sql); null } catch (e: SQLException) { e.message } }

    @Test
    fun `no rows are lost when the script goes on after an error`() = db { c ->
        c.script("CREATE TABLE migration_check (own text)")
        val script = SqliteMigration.generate(family(parent), family(required))
        c.script(SqliteDdlGenerator.generate(family(parent)))
        rows.forEach { c.script(it) }
        assertTrue(c.stubborn(script).any { "Abbruch, bis hierher alles zurückgenommen" in it })
        assertEquals(listOf("1|null"), c.lines("SELECT * FROM t"))
        assertEquals(listOf("1|1"), c.lines("SELECT * FROM k"))
        assertEquals(listOf("migration_check"), c.lines("SELECT name FROM sqlite_schema WHERE name = 'migration_check'"))
    }

    @Test
    fun `the script stops with foreign keys on and for columns the model does not know`() = db { c ->
        val target = family(parent.copy(uniqueConstraints = listOf(UniqueConstraint("u", null, listOf("a")))))
        val script = SqliteMigration.generate(family(parent), target)
        c.script(SqliteDdlGenerator.generate(family(parent)))
        rows.forEach { c.script(it) }
        c.script("PRAGMA foreign_keys = ON; BEGIN")
        assertTrue(c.stubborn(script).any { "Abbruch, bis hierher alles zurückgenommen" in it })
        assertEquals(listOf("1|1"), c.lines("SELECT * FROM k"))
        runCatching { c.script("ROLLBACK") }
        c.script("ALTER TABLE t ADD COLUMN unknown text DEFAULT 'x'")
        assertTrue(c.stubborn(script).any { "Abbruch, bis hierher alles zurückgenommen" in it })
        assertEquals(listOf("1|null|x"), c.lines("SELECT * FROM t"))
        c.script("ALTER TABLE t DROP COLUMN unknown")
        c.script(script)
        assertEquals(listOf("1|null") to listOf("1|1"), c.lines("SELECT * FROM t") to c.lines("SELECT * FROM k"))
    }

    @Test
    fun `a column the database calls otherwise is an error, not a string`() = db { c ->
        val old = model(table("t", id, column("zip code")))
        val script = SqliteMigration.generate(old, model(table("t", id, column("zip code").copy(notNull = true))))
        c.script("CREATE TABLE t (id integer NOT NULL PRIMARY KEY, zipcode text); INSERT INTO t VALUES (1, '1234')")
        assertTrue(c.stubborn(script).any { "Abbruch, bis hierher alles zurückgenommen" in it })
        assertEquals(listOf("1|1234"), c.lines("SELECT * FROM t"))
    }

    @Test
    fun `no rows are lost when the database is locked at the beginning`() {
        val file = Files.createTempFile("migration", ".db")
        try {
            DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
                c.script("PRAGMA busy_timeout = 0")
                c.script(SqliteDdlGenerator.generate(family(parent)))
                rows.forEach { c.script(it) }
                val script = SqliteMigration.generate(family(parent), family(required))
                // the lock goes at different places
                for (place in listOf("SAVEPOINT", "PRAGMA legacy_alter_table = ON", "ALTER TABLE t RENAME", "CREATE TABLE t", "INSERT INTO t", "DROP TABLE migration_old_1")) {
                    val (begin, rest) = script.substringBefore(place) to place + script.substringAfter(place)
                    DriverManager.getConnection("jdbc:sqlite:$file").use { other ->
                        other.script("BEGIN IMMEDIATE")
                        assertTrue(c.stubborn(begin).any { "locked" in it })
                        other.script("ROLLBACK")
                    }
                    c.stubborn(rest)
                    assertEquals(listOf("1|null"), c.lines("SELECT * FROM t"), place)
                    c.clear()
                    c.script(SqliteDdlGenerator.generate(family(parent)))
                    rows.forEach { c.script(it) }
                }
            }
        } finally {
            Files.delete(file)
        }
    }

    @Test
    fun `no rows are lost when own SQL ends the transaction`() = db { c ->
        val old = family(parent)
        for (sql in listOf("ROLLBACK;", "CREATE TABLE seed (id integer NOT NULL);\nINSERT OR ROLLBACK INTO seed VALUES (NULL);")) {
            c.clear()
            c.script(SqliteDdlGenerator.generate(old))
            rows.forEach { c.script(it) }
            c.stubborn(SqliteMigration.generate(old, family(required).copy(sqlBlocks = listOf(SqlBlock("s", "seed", SqlPosition.BEFORE_TABLES, sql)))))
            assertEquals(listOf("1|null"), c.lines("SELECT * FROM t"), sql)
        }
        c.clear()
        val script = SqliteMigration.generate(old, family(required).copy(sqlBlocks = listOf(SqlBlock("s", "seed", SqlPosition.BEFORE_TABLES, "BEGIN;\nCREATE TABLE seed (id integer);\nCOMMIT;"))))
        assertContains(script, "-- Eigenes SQL „seed“ beginnt oder beendet Transaktionen")
        c.script(SqliteDdlGenerator.generate(old))
        rows.forEach { c.script(it) }
        assertTrue(c.stubborn(script).any { "Abbruch, bis hierher alles zurückgenommen" in it })
        assertEquals(listOf("1|null"), c.lines("SELECT * FROM t"))
    }

    @Test
    fun `an unknown table of an earlier attempt stays`() = db { c ->
        val script = SqliteMigration.generate(family(parent), family(required))
        val name = Regex("migration_old_1_[0-9a-f]+").find(script)!!.value
        assertFalse(name in SqliteMigration.generate(family(parent), family(parent.copy(strict = true))))
        c.migrate(family(parent), family(required), "CREATE TABLE migration_old_1 (own text)")
        assertEquals(listOf("migration_old_1"), c.lines("SELECT name FROM sqlite_schema WHERE name GLOB 'migration_old_*'"))
    }

    @Test
    fun `names that cannot change places stop the script`() = db { c ->
        fun check(d: Diagram) = d.copy(tables = d.tables.map { it.copy(checkConstraints = listOf(CheckConstraint("c", null, "id > 0"))) })
        val columns = model(table("t", id, column("x"), column("y")))
        val swapped = check(columns.copy(tables = columns.tables.map { t -> t.copy(columns = t.columns.map { c -> c.copy(name = mapOf("x" to "y", "y" to "x")[c.name] ?: c.name) }) }))
        val two = model(table("t", id, column("x")), table("u", id, column("x")))
        val exchanged = check(two.copy(tables = two.tables.map { it.copy(name = if (it.name == "t") "u" else "t") }))
        for ((old, new) in listOf(columns to swapped, two to exchanged)) {
            val values = if (old === columns) "INSERT INTO t VALUES (1, 'x', 'y')" else "INSERT INTO t VALUES (1, 'x'); INSERT INTO u VALUES (2, 'y')"
            c.migrate(old, new, values)
            assertEquals(if (old === columns) listOf("1|x|y") else listOf("2|y"), c.lines(if (old === columns) "SELECT id, y, x FROM t" else "SELECT * FROM t"))
            c.clear()
            c.script(SqliteDdlGenerator.generate(old) + values + "; CREATE TABLE migration_tmp_1 (own text); CREATE VIEW broken AS SELECT zz FROM missing;")
            assertTrue(c.stubborn(SqliteMigration.generate(old, new)).any { "Abbruch, bis hierher alles zurückgenommen" in it })
            assertEquals(if (old === columns) listOf("1|x|y") else listOf("1|x"), c.lines("SELECT * FROM t"))
            c.script("DROP VIEW broken")
        }
    }

    @Test
    fun `a name taken over may stand in a trigger`() = db { c ->
        val trigger = "CREATE TRIGGER x AFTER UPDATE ON t BEGIN UPDATE u SET a = 'x'; END"
        val script = c.migrate(model(table("t", id, column("a")), table("u", id, column("a"))), model(table("t", id, column("a")).copy(name = "u")), trigger, "INSERT INTO t VALUES (1, 'a')", "INSERT INTO u VALUES (2, 'b')")
        assertContains(script, "-- Trigger, die u erwähnen, meinen jetzt migration_old_u_")
        assertEquals(listOf("1|a"), c.lines("SELECT * FROM u"))
    }

    @Test
    fun `rows without a parent stop a new foreign key only`() = db { c ->
        val none = family(parent).copy(relationships = emptyList())
        c.script(SqliteDdlGenerator.generate(none))
        c.script("INSERT INTO k VALUES (1, 5)")
        assertTrue(c.stubborn(SqliteMigration.generate(none, family(parent))).any { "neuen Fremdschlüssel" in it })
        assertEquals("k|CREATE TABLE k (id, t_id)", c.lines("SELECT name || '|CREATE TABLE k (' || (SELECT group_concat(name, ', ') FROM pragma_table_info('k')) || ')' FROM sqlite_schema WHERE name = 'k' AND sql NOT LIKE '%REFERENCES%'").single())
        // an older one, also to columns without a key
        c.migrate(family(parent), family(required), "PRAGMA foreign_keys = OFF", "INSERT INTO k VALUES (1, 5)")
        assertEquals(listOf("1|5"), c.lines("SELECT * FROM k"))
        // another action does not make it a new one, and next to it a new one is checked alone
        val setNull = family(parent).let { d -> d.copy(relationships = d.relationships.map { it.copy(onDelete = ReferentialAction.SET_NULL) }) }
        c.migrate(family(parent), setNull, "PRAGMA foreign_keys = OFF", "INSERT INTO k VALUES (1, 5)")
        val second = family(parent).let { d -> d.copy(tables = d.tables.map { if (it.id == "k") it.copy(columns = it.columns + column("own", "integer")) else it }) }
        val both = second.copy(relationships = second.relationships + Relationship("r2", null, "t", "k", listOf(ColumnPair("own", "id"))))
        c.migrate(second, both, "PRAGMA foreign_keys = OFF", "INSERT INTO k VALUES (1, 5, NULL)")
        assertEquals(listOf("1|5|null"), c.lines("SELECT * FROM k"))
        // free text
        val text = second.copy(tables = second.tables.map { t -> t.copy(columns = t.columns.map { if (it.id == "own") it.copy(rawConstraint = "REFERENCES t (a)") else it }) })
        assertContains(c.migrate(text, text.copy(tables = text.tables.map { if (it.id == "k") it.copy(checkConstraints = listOf(CheckConstraint("c", null, "id > 0"))) else it })), "k: Fremdschlüssel nicht geprüft")
        fun loose(check: String?) = family(parent).let { d -> d.copy(tables = d.tables.map { if (it.id == "k") it.copy(checkConstraints = listOfNotNull(check?.let { CheckConstraint("c", null, it) })) else it }, relationships = d.relationships.map { it.copy(columns = listOf(ColumnPair("t_id", "a"))) }) }
        assertContains(c.migrate(loose(null), loose("id > 0")), "k: Fremdschlüssel nicht geprüft")
    }

    @Test
    fun `hidden row numbers stay, a new number is announced`() = db { c ->
        val plain = table("t", column("a"), column("n", "int"))
        c.migrate(model(plain), model(plain.copy(columns = listOf(column("a").copy(notNull = true), column("n", "int")))), "INSERT INTO t VALUES ('x', 1), ('y', 2)", "DELETE FROM t WHERE a = 'x'")
        assertEquals(listOf("2|y"), c.lines("SELECT rowid, a FROM t"))
        assertContains(SqliteMigration.generate(model(table("t", column("n", "int").copy(primaryKey = true))), model(table("t", column("n", "integer").copy(primaryKey = true)))), "Zeilen ohne Wert bekommen eine Nummer")
    }

    @Test
    fun `numbers go on, foreign keys and triggers of others stay`() = db { c ->
        val auto = id.copy(identity = Identity.AUTOINCREMENT)
        val before = family(table("t", auto, column("a"))).copy(sqlBlocks = listOf(SqlBlock("s", "log", SqlPosition.AT_END, "CREATE TRIGGER own AFTER INSERT ON t BEGIN DELETE FROM k WHERE id = 99; END;")))
        val after = before.copy(tables = before.tables.map { if (it.id == "t") it.copy(name = "tt", checkConstraints = listOf(CheckConstraint("c", null, "id > 0"))) else it })
        val script = c.migrate(before, after, "INSERT INTO t VALUES (9, 'x')", "DELETE FROM t", "CREATE TRIGGER other AFTER INSERT ON k BEGIN UPDATE t SET a = 'y'; END")
        assertContains(script, "Eigenes SQL „log“ enthält Trigger")
        c.script("INSERT INTO tt (a) VALUES ('x'); INSERT INTO k VALUES (1, 10)")
        assertEquals(listOf("10|y"), c.lines("SELECT * FROM tt"))
        c.script("DELETE FROM tt")
        assertEquals(emptyList(), c.lines("SELECT * FROM k"))
    }

    @Test
    fun `strict tables and other rebuilds`() = db { c ->
        val plain = table("t", id, column("a", "varchar(9)"), column("b", "numeric"), column("v", "integer"))
        val strict = plain.copy(strict = true, columns = listOf(id, column("a"), column("v", "any")))
        val withoutRowid = plain.copy(withoutRowid = true, columns = plain.columns.reversed())
        val upper = plain.copy(name = "T", columns = plain.columns.map { if (it.id == "a") it.copy(name = "A") else it })
        val view = Table("w", "w", Bounds(0, 0), view = ViewDefinition("SELECT a FROM t"))
        val models = listOf(plain, strict, withoutRowid, upper, plain.copy(columns = plain.columns + column("d").copy(default = ColumnDefault.Expression("CURRENT_TIMESTAMP"), notNull = true))).map { model(it, view.copy(view = ViewDefinition("SELECT a FROM ${it.name}"))) }
        for (a in models) for (b in models) if (a != b) check(c).check(a, b)
        c.migrate(models[0], models[1], "INSERT INTO t VALUES (1, 'x', 1.5, 2)")
        assertEquals(listOf("1|x|2|1.5"), c.lines("SELECT * FROM t"))
    }

    @Test
    fun `simple changes need no new table`() {
        fun script(vararg columns: Column) = SqliteMigration.generate(model(table("t", id, column("a"), column("b"))), model(table("t", id, *columns)))
        val added = script(column("a"), column("b"), column("c", "integer").copy(notNull = true, default = ColumnDefault.Expression("0")), column("d", "integer").copy(rawConstraint = "GENERATED ALWAYS AS (id * 2)"))
        assertContains(added, "ALTER TABLE t ADD COLUMN c integer DEFAULT (0) NOT NULL;")
        assertContains(added, "ALTER TABLE t ADD COLUMN d integer GENERATED ALWAYS AS (id * 2);")
        assertContains(script(column("b")), "-- ALTER TABLE t DROP COLUMN a;")
        assertContains(script(column("a").copy(name = "x"), column("b")), "ALTER TABLE t RENAME COLUMN a TO x;")
        for (s in listOf(added, script(column("b")), script(column("a").copy(name = "x"), column("b")))) assertFalse("CREATE TABLE" in s, s)
        assertContains(script(column("a"), column("b", "varchar(5)")), "CREATE TABLE t")
    }

    @Test
    fun `which types keep every value`() = db { c ->
        val types = listOf("integer", "text", "real", "blob", "numeric", "any", "varchar(3)", "")
        val values = listOf("7", "-1.5", "'007'", "'1.0'", "'x'", "x'31'", "9007199254740993", "1.0")
        for (from in types) {
            for (to in types) {
                c.clear()
                c.script("CREATE TABLE a (v $from); CREATE TABLE b (v $to);")
                values.forEach { c.script("INSERT INTO a VALUES ($it)") }
                c.script("INSERT INTO b SELECT v FROM a")
                val same = c.lines("SELECT count(*) FROM a JOIN b ON a.rowid = b.rowid WHERE typeof(a.v) || quote(a.v) <> typeof(b.v) || quote(b.v)").single() == "0"
                if (SqliteTypes.keepsValues(from, false, to, false)) assertTrue(same, "$from → $to")
            }
        }
        assertFalse(SqliteTypes.keepsValues("text", false, "integer", false))
        assertTrue(SqliteTypes.keepsValues("text", false, "ANY", true) && !SqliteTypes.keepsValues("text", false, "ANY", false))
    }
}
