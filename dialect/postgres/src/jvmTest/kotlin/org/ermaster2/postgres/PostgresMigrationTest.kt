package org.ermaster2.postgres

import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the script says; that it works is checked in a real database ([PostgresMigrationDatabaseTest]). */
class PostgresMigrationTest {
    private fun model(vararg columns: Column, blocks: List<SqlBlock> = emptyList(), options: String = "") =
        Diagram(database = Database.POSTGRESQL, sqlBlocks = blocks, tables = listOf(Table("t", "t", Bounds(0, 0), columns = columns.toList(), rawOptions = options)))

    private fun type(from: String, to: String) = PostgresMigration.generate(model(Column("c", "c", from)), model(Column("c", "c", to)))

    @Test
    fun `nothing to do`() = assertEquals("/* Für die Datenbank ändert sich nichts. */\n", type("int4", "integer"))

    @Test
    fun `a type that holds every value is changed, any other only as a comment`() {
        for ((from, to) in listOf(
            "varchar(10)" to "varchar(20)", "varchar(10)" to "text", "integer" to "bigint", "numeric(10,2)" to "numeric(12,2)", "integer" to "numeric(12,2)",
            "varchar(10)[]" to "varchar(20)[]", "timestamp(3)" to "timestamp", "date" to "timestamp", "uuid" to "text", "char" to "char(2)",
        )) {
            assertContains(type(from, to), "\nALTER TABLE t ALTER COLUMN c TYPE $to", message = "$from → $to")
        }
        for ((from, to) in listOf(
            "varchar(20)" to "varchar(10)", "text" to "varchar(20)", "varchar" to "varchar(20)", "bigint" to "integer", "numeric(10,2)" to "numeric(11,4)", "numeric" to "numeric(10,2)", "bigint" to "numeric(12,2)",
            "timestamp" to "date", "timestamp" to "timestamptz", "text" to "text[]", "bigint" to "double precision", "status" to "text", "inet" to "text", "json" to "jsonb",
        )) {
            val sql = type(from, to)
            assertContains(sql, "-- c: $from → $to kann fehlschlagen", message = sql)
            assertContains(sql, "\n-- ALTER TABLE t ALTER COLUMN c TYPE $to")
            assertFalse("\nALTER TABLE" in sql, sql)
        }
    }

    @Test
    fun `what deletes data is a comment`() {
        val keep = Column("a", "a", "integer")
        val sql = PostgresMigration.generate(model(keep, Column("b", "b", "integer", notNull = true)), model(keep))
        assertContains(sql, "\n-- ALTER TABLE t DROP COLUMN b;\n-- Bleibt b stehen, verlangt sie weiter einen Wert")
        val gone = PostgresMigration.generate(model(keep), Diagram(database = Database.POSTGRESQL))
        assertTrue(gone.lines().any { it == "-- DROP TABLE t;" } && gone.lines().none { it.startsWith("DROP") }, gone)
    }

    @Test
    fun `a required column without a default is announced`() {
        val keep = Column("a", "a", "integer")
        assertContains(PostgresMigration.generate(model(keep), model(keep, Column("b", "b", "integer", notNull = true))), "-- b ist NOT NULL ohne Default: schlägt fehl, wenn die Tabelle Zeilen enthält.\nALTER TABLE t ADD COLUMN b integer NOT NULL;\n")
        assertFalse("ohne Default" in PostgresMigration.generate(model(keep), model(keep, Column("b", "b", "serial", notNull = true))))
    }

    @Test
    fun `changed own SQL, table options and free constraints are left to the user`() {
        val sql = PostgresMigration.generate(
            model(Column("a", "a", "integer", rawConstraint = "REFERENCES x"), blocks = listOf(SqlBlock("b", "touch", sql = "SELECT 1;"), SqlBlock("c", "gone", sql = "SELECT 2;"))),
            model(Column("a", "a", "integer"), blocks = listOf(SqlBlock("b", "touch", sql = "SELECT 3;"), SqlBlock("n", "new", sql = "SELECT 4;")), options = "WITH (fillfactor=70)"),
        )
        assertContains(sql, "-- new\nSELECT 4;")
        assertFalse("SELECT 3" in sql || "SELECT 2" in sql, sql)
        for (hint in listOf("Eigenes SQL „touch“ geändert", "Eigenes SQL „gone“ entfernt", "t: Tabellenoptionen geändert, vorher „“, jetzt „WITH (fillfactor=70)“", "t.a: Constraint geändert, vorher „REFERENCES x“, jetzt „“")) assertContains(sql, "\n-- $hint\n")
    }

    @Test
    fun `free text that stands in the way or stays behind is announced`() {
        fun parent(key: String) = Table("p", "p", Bounds(0, 0), columns = listOf(Column("a", "a", "integer", primaryKey = key == "a"), Column("b", "b", "integer", primaryKey = key == "b")))
        val child = Table("c", "c", Bounds(0, 0), columns = listOf(Column("p", "p_a", "integer", rawConstraint = "REFERENCES p (a)")))
        val moved = PostgresMigration.generate(Diagram(database = Database.POSTGRESQL, tables = listOf(parent("a"), child)), Diagram(database = Database.POSTGRESQL, tables = listOf(parent("b"), child)))
        assertTrue(moved.indexOf("von Hand löschen: c: REFERENCES p (a)\n") in 1 until moved.indexOf("DROP CONSTRAINT p_pkey;"), moved)

        fun exclude(column: String) = model(Column("a", "a", "integer"), Column("b", "b", "integer")).let { d -> d.copy(tables = d.tables.map { it.copy(rawConstraints = listOf("EXCLUDE ($column WITH =)")) }) }
        val changed = PostgresMigration.generate(exclude("a"), exclude("b"))
        assertContains(changed, "\n-- ALTER TABLE t ADD EXCLUDE (b WITH =);\n")
        assertContains(changed, "EXCLUDE (a WITH =)\n")
    }

    @Test
    fun `columns that end up in another order are named`() {
        val a = Column("a", "a", "integer")
        val b = Column("b", "b", "integer")
        assertContains(PostgresMigration.generate(model(a), model(b, a)), "-- t: Die Spalten stehen in anderer Reihenfolge als im Modell")
        assertFalse("Reihenfolge" in PostgresMigration.generate(model(a), model(a, b)))
    }

    @Test
    fun `names are shortened as PostgreSQL does it`() {
        assertEquals("t_a_b_key", objectName("t", "a_b", "key"))
        val name = objectName("a".repeat(50), "b".repeat(50), "fkey")
        assertEquals(63, name.length)
        assertEquals("a".repeat(29) + "_" + "b".repeat(28) + "_fkey", name)
        assertEquals("顧".repeat(19) + "_pkey", objectName("顧".repeat(30), null, "pkey"))
    }
}
