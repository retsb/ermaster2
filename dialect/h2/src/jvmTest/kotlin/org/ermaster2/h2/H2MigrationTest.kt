package org.ermaster2.h2

import org.ermaster2.erm.MigrationCases
import org.ermaster2.erm.MigrationCheck
import org.ermaster2.erm.MigrationSamples
import org.ermaster2.erm.TestCorpus
import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.sql.Connection
import java.sql.Driver
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class H2NewestMigrationTest : H2MigrationTest() {
    override val driver: Driver = org.h2.Driver()
}

class H2OldestMigrationTest : H2MigrationTest() {
    override val driver: Driver = oldestDriver()
}

/** Creates the old schema in a real H2, runs the migration, also the parts that are commented out, and compares with the new schema created from scratch. */
abstract class H2MigrationTest {
    protected abstract val driver: Driver
    private val samples = MigrationSamples(Database.H2)

    private fun <T> db(block: (Connection) -> T): T = driver.connect("jdbc:h2:mem:", Properties()).use(block)
    private fun Connection.execute(sql: String) = createStatement().use { it.execute(sql); Unit }
    private fun Connection.lines(sql: String): List<String> =
        createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add((1..rs.metaData.columnCount).joinToString("|") { rs.getString(it).orEmpty().ifEmpty { "null" } }) } } }

    private fun check(c: Connection) = MigrationCheck(
        create = { c.execute("DROP ALL OBJECTS"); c.execute(H2DdlGenerator.generate(it)) },
        run = { c.execute(it) },
        catalog = { catalog(c) },
        generate = H2Migration::generate,
    )

    /** Tables, columns in their order, constraints and indexes by what they consist of, views, comments. */
    private fun catalog(c: Connection): List<String> {
        // as H2 writes them itself: information_schema has the old names of renamed columns until the database is opened again
        val constraints = c.lines("SCRIPT NODATA").filter { it.startsWith("ALTER TABLE") && " ADD CONSTRAINT " in it }.map { it.replace(Regex("(\"\\.\")CONSTRAINT_[0-9A-F_]+\""), "$1?\"").replace(" NOCHECK", "") }
        return (
            c.lines("SELECT 'table', table_schema, table_name, remarks FROM information_schema.tables WHERE table_schema <> 'INFORMATION_SCHEMA' AND table_type = 'BASE TABLE'") +
                // H2 writes the conditions of a query in an order of its own
                c.lines("SELECT 'view', table_schema, table_name, view_definition, (SELECT t.remarks FROM information_schema.tables t WHERE t.table_schema = v.table_schema AND t.table_name = v.table_name) FROM information_schema.views v WHERE table_schema <> 'INFORMATION_SCHEMA'").map { it.substringBefore("WHERE") + it.substringAfter("WHERE", "").split(Regex("\\W+")).sorted() } +
                c.lines(
                    "SELECT 'column', c.table_schema, c.table_name, c.ordinal_position, c.column_name, c.data_type, c.character_maximum_length, c.numeric_precision, c.numeric_scale, c.datetime_precision, c.is_nullable, c.column_default, c.is_identity, c.identity_generation, c.identity_maximum, " +
                        "c.is_generated, c.generation_expression, c.remarks FROM information_schema.columns c JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name AND t.table_type = 'BASE TABLE' WHERE c.table_schema <> 'INFORMATION_SCHEMA'",
                ) +
                constraints +
                c.lines("SELECT 'index', i.table_schema, i.table_name, i.index_name, i.index_type_name, i.remarks, (SELECT LISTAGG(k.column_name || ' ' || k.ordering_specification, ',') WITHIN GROUP (ORDER BY k.ordinal_position) FROM information_schema.index_columns k WHERE k.index_schema = i.index_schema AND k.index_name = i.index_name) FROM information_schema.indexes i WHERE NOT i.is_generated")
            ).sorted()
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
    fun `rows survive`() = db { c ->
        samples.rows.forEach { check(c).rows(it) { sql -> c.lines(sql) } }
    }

    @Test
    fun `the numbers go on, also in a table of another schema`() = db { c ->
        for (name in listOf("identity comes", "a schema of its own")) {
            val (from, to) = samples.pairs.getValue(name)
            c.execute("DROP ALL OBJECTS")
            c.execute(H2DdlGenerator.generate(from))
            val (old, new) = if (name == "identity comes") "t" to "t" else "s1.a" to "s2.a"
            c.execute("INSERT INTO $old (id, n) VALUES (0, 1), (7, 2)")
            c.execute(H2Migration.generate(from, to))
            c.execute("INSERT INTO $new (n) VALUES (3)")
            assertEquals(listOf("0|1", "7|2", "8|3"), c.lines("SELECT id, n FROM $new ORDER BY id"), name)
        }
    }

    @Test
    fun `a check of own SQL stays`() = db { c ->
        c.execute(H2DdlGenerator.generate(samples.ownCheck.first))
        c.execute(H2Migration.generate(samples.ownCheck.first, samples.ownCheck.second))
        assertEquals(listOf("OWN"), c.lines("SELECT constraint_name FROM information_schema.table_constraints"))
    }

    @Test
    fun `several migrations in a row`() = db { c ->
        fun run(vararg versions: Diagram) {
            c.execute("DROP ALL OBJECTS")
            c.execute(H2DdlGenerator.generate(versions.first()))
            versions.toList().zipWithNext { a, b -> c.execute(H2Migration.generate(a, b)) }
        }
        // a key takes over the index that is there; both go
        val (both, key) = samples.pairs.getValue("an index and a key over the same column")
        val none = both.copy(tables = both.tables.map { it.copy(indexes = emptyList(), uniqueConstraints = emptyList()) })
        val index = both.copy(tables = both.tables.map { it.copy(uniqueConstraints = emptyList()) })
        run(index, both, key, none)
        run(index, both, none)
        assertEquals(emptyList(), c.lines("SELECT index_name FROM information_schema.indexes"))

        // of the checks without a name in own SQL and in the model none of the model's old ones stays
        fun check(expression: String?) = samples.ownCheck.second.let { d ->
            d.copy(sqlBlocks = d.sqlBlocks.map { it.copy(sql = "ALTER TABLE t ADD CHECK (n > 5);") }, tables = d.tables.map { it.copy(checkConstraints = listOfNotNull(expression?.let { sql -> CheckConstraint("k", null, sql) })) })
        }
        run(check(null), check("n > 1"), check("n > 2"))
        assertEquals(listOf("\"N\" > 2"), c.lines("SELECT check_clause FROM information_schema.check_constraints"))
        assertTrue("Eigenes SQL gibt t Checks ohne Namen" in H2Migration.generate(check("n > 1"), check("n > 2")))
    }

    @Test
    fun `names H2 keeps in the same way are no rename`() {
        fun table(schema: String?, name: String, key: String) = samples.ownCheck.second.let { d -> d.copy(sqlBlocks = emptyList(), tables = d.tables.map { it.copy(schema = schema, name = name, uniqueConstraints = listOf(UniqueConstraint("u", key, listOf("n")))) }) }
        for ((from, to) in listOf(table(null, "t", "uq") to table("PUBLIC", "T", "UQ"), table("s1", "t", "uq") to table("S1", "t", "uq"))) {
            val script = H2Migration.generate(from, to)
            assertFalse("RENAME" in script || "CREATE TABLE" in script, script)
        }
    }

    @Test
    fun `a copy says what it leaves behind`() {
        val old = Column("n", "n", "integer")
        fun table(schema: String, vararg columns: Column) = Diagram(database = Database.H2, tables = listOf(Table("t", "t", Bounds(0, 0), schema = schema, columns = columns.toList())))
        val script = H2Migration.generate(table("s1", old, Column("m", "m", "integer"), Column("k", "k", "integer")), table("s2", old.copy(notNull = true), Column("m", "m", "integer", rawConstraint = "GENERATED ALWAYS AS (n * 2)")))
        assertTrue("Nicht kopiert, weil die neue Tabelle sie nicht hat oder berechnet: m, k" in script && "n wird NOT NULL" in script, script)
    }

    @TestFactory
    fun `random changes of the corpus`(): List<DynamicTest> = TestCorpus.filesFor(Database.H2).map { file ->
        DynamicTest.dynamicTest(TestCorpus.label(file)) {
            val model: Diagram = TestCorpus.loadFor(file, Database.H2)
            db { c ->
                val failures = (1..MigrationCheck.SEEDS).flatMap { seed -> check(c).random(samples, TestCorpus.label(file), if (seed % 2 == 0) MigrationCases.withAppIds(model) else model, seed).let { (n, failed) -> checked += n; failed } }
                (1..MigrationCheck.SEEDS / 3).forEach { check(c).chain(samples, model, it) }
                if (failures.isNotEmpty()) fail(failures.joinToString("\n\n").take(20_000))
            }
        }
    } + DynamicTest.dynamicTest("enough of them are valid") { assertTrue(checked > 100, "$checked") }

    private var checked = 0

    @Test
    fun `what may change values is commented out`() {
        for ((from, to) in listOf("integer" to "bigint", "varchar(10)" to "varchar(20)", "varchar(10)" to "varchar", "numeric(5,2)" to "numeric(7,3)", "enum('a')" to "enum('b', 'a')", "date" to "timestamp", "bigint" to "numeric(19)")) assertTrue(H2Types.widens(from, to), "$from → $to")
        for ((from, to) in listOf("bigint" to "integer", "varchar(20)" to "varchar(10)", "varchar" to "varchar(10)", "numeric(5,2)" to "numeric(5,1)", "enum('a', 'b')" to "enum('a')", "timestamp" to "date", "integer" to "float(10)", "binary(2)" to "binary(4)", "enum('a') array" to "enum('a', 'b')", "bigint" to "double precision", "varchar(5)" to "integer")) assertFalse(H2Types.widens(from, to), "$from → $to")
    }
}
