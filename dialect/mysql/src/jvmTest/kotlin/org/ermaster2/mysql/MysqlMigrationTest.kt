package org.ermaster2.mysql

import org.ermaster2.model.Bounds
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the script says; that it works is checked in real servers ([MysqlMigrationDatabaseTest]). */
class MysqlMigrationTest {
    private fun model(vararg columns: Column, database: Database = Database.MYSQL, blocks: List<SqlBlock> = emptyList(), options: String = "", constraints: List<String> = emptyList()) =
        Diagram(database = database, sqlBlocks = blocks, tables = listOf(Table("t", "t", Bounds(0, 0), columns = columns.toList(), rawOptions = options, rawConstraints = constraints)))

    private fun int(name: String) = Column(name, name, "int")
    private fun type(from: String, to: String) = MysqlMigration.generate(model(Column("c", "c", from)), model(Column("c", "c", to)))

    @Test
    fun `nothing to do`() = assertEquals("/* Für die Datenbank ändert sich nichts. */\n", type("integer", "int"))

    @Test
    fun `a type that holds every value is changed, any other only as a comment`() {
        for ((from, to) in listOf(
            "varchar(10)" to "varchar(20)", "varchar(100)" to "text", "int" to "bigint", "int unsigned" to "bigint", "decimal(10,2)" to "decimal(12,2)", "int" to "decimal(12,2)", "text" to "longtext",
            "date" to "datetime", "datetime" to "datetime(3)", "enum('a','b')" to "enum('b','a','c')", "boolean" to "int", "varbinary(10)" to "blob", "int" to "varchar(11)", "int(11)" to "int",
        )) {
            val sql = type(from, to)
            assertContains(sql, "\nALTER TABLE t MODIFY COLUMN c $to;", message = "$from → $to")
        }
        for ((from, to) in listOf(
            "varchar(20)" to "varchar(10)", "varchar(20000)" to "text", "text" to "varchar(20)", "bigint" to "int", "int" to "int unsigned", "int unsigned" to "int", "decimal(10,2)" to "decimal(11,4)", "bigint" to "double",
            "datetime" to "date", "datetime(3)" to "datetime", "enum('a','b')" to "enum('a')", "int" to "varchar(10)", "blob" to "text", "float" to "double", "timestamp" to "datetime", "json" to "text", "varchar(20) character set latin1" to "varchar(20)",
        )) {
            val sql = type(from, to)
            assertContains(sql, "-- c: $from → $to kann fehlschlagen", message = sql)
            assertContains(sql, "\n-- ALTER TABLE t MODIFY COLUMN c $to;")
            assertFalse("\nALTER TABLE" in sql, sql)
        }
    }

    @Test
    fun `the head says that nothing is rolled back, and strict mode is on for the script only`() {
        val sql = type("int", "bigint")
        assertContains(sql, "MySQL kann Schemaänderungen nicht zurückrollen")
        assertContains(sql, "\nSET SESSION sql_mode = CONCAT(@@SESSION.sql_mode, ',STRICT_ALL_TABLES,NO_AUTO_VALUE_ON_ZERO');\n")
        assertTrue(sql.endsWith("\nSET SESSION sql_mode = @old_sql_mode;\n"), sql)
    }

    @Test
    fun `one statement repeats the whole column`() {
        val old = Column("a", "a", "varchar(10)", notNull = true, default = ColumnDefault.Literal("x"), comment = "it's\nold", collation = "utf8mb4_bin")
        assertContains(MysqlMigration.generate(model(int("b"), old), model(old.copy(type = "varchar(20)"), int("n"), int("b"))), "\nALTER TABLE t\n\tMODIFY COLUMN a varchar(20) COLLATE utf8mb4_bin NOT NULL DEFAULT 'x' COMMENT 'it''s\\nold' FIRST,\n\tADD COLUMN n int AFTER a;\n")
    }

    @Test
    fun `what deletes data is a comment`() {
        val sql = MysqlMigration.generate(model(int("a"), int("b").copy(notNull = true)), model(int("a")))
        assertContains(sql, "\n-- ALTER TABLE t DROP COLUMN b;\n-- Bleibt b stehen, verlangt sie weiter einen Wert")
        val gone = MysqlMigration.generate(model(int("a")), Diagram(database = Database.MYSQL))
        assertTrue(gone.lines().any { it == "-- DROP TABLE t;" } && gone.lines().none { it.startsWith("DROP") }, gone)
    }

    @Test
    fun `a required column without a default is announced`() {
        assertContains(MysqlMigration.generate(model(int("a")), model(int("a"), int("b").copy(notNull = true))), "-- b ist NOT NULL ohne Default: Vorhandene Zeilen bekommen 0")
        assertFalse("ohne Default" in MysqlMigration.generate(model(int("a")), model(int("a"), int("b").copy(notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT))))
    }

    @Test
    fun `an inline check is part of the column in MariaDB and one of the table in MySQL`() {
        fun change(database: Database) = MysqlMigration.generate(model(int("a").copy(rawConstraint = "CHECK (a > 0)"), database = database), model(int("a").copy(type = "bigint", rawConstraint = "CHECK (a > 0)"), database = database))
        assertContains(change(Database.MARIADB), "\nALTER TABLE t MODIFY COLUMN a bigint CHECK (a > 0);\n")
        assertContains(change(Database.MYSQL), "\nALTER TABLE t MODIFY COLUMN a bigint;\n")
    }

    @Test
    fun `names the server gave are looked up`() {
        fun checks(vararg expressions: String) = model(int("a"), int("b")).let { d -> d.copy(tables = d.tables.map { t -> t.copy(checkConstraints = expressions.map { CheckConstraint(it, null, it) }) }) }
        val sql = MysqlMigration.generate(checks("a > 0", "b > 0"), checks("b > 0"))
        assertContains(sql, "information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_TYPE = 'CHECK' AND CONSTRAINT_NAME REGEXP '_chk_[0-9]+${'$'}' AND CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 't')")
        // the one that stays is dropped with it, so it comes again
        assertContains(sql, "\nALTER TABLE t ADD CHECK (b > 0);\n")
    }

    @Test
    fun `changed own SQL, table options and free constraints are left to the user`() {
        val sql = MysqlMigration.generate(
            model(int("a").copy(rawConstraint = "REFERENCES x (id)"), blocks = listOf(SqlBlock("b", "touch", sql = "SELECT 1;"), SqlBlock("c", "gone", sql = "SELECT 2;"))),
            model(int("a"), blocks = listOf(SqlBlock("b", "touch", sql = "SELECT 3;"), SqlBlock("n", "new", sql = "SELECT 4;")), options = "ENGINE = MyISAM"),
        )
        assertContains(sql, "-- new\nSELECT 4;")
        assertFalse("SELECT 3" in sql || "SELECT 2" in sql, sql)
        for (hint in listOf("Eigenes SQL „touch“ geändert", "Eigenes SQL „gone“ entfernt", "t: Tabellenoptionen geändert, vorher „“, jetzt „ENGINE = MyISAM“", "t.a: Constraint geändert, vorher „REFERENCES x (id)“, jetzt „“")) assertContains(sql, "\n-- $hint\n")
    }

    @Test
    fun `the free text of a column belongs to its definition, keys apart`() {
        val old = Column("a", "a", "datetime")
        assertContains(MysqlMigration.generate(model(old), model(old.copy(rawConstraint = "ON UPDATE CURRENT_TIMESTAMP"))), "MODIFY COLUMN a datetime ON UPDATE CURRENT_TIMESTAMP;")
        val changed = MysqlMigration.generate(model(int("a").copy(rawConstraint = "UNIQUE KEY")), model(int("a").copy(type = "bigint", rawConstraint = "UNIQUE KEY")))
        assertContains(changed, "MODIFY COLUMN a bigint;")
        assertFalse("Von Hand" in changed, changed)
    }

    @Test
    fun `an index as free text is dropped by its name`() {
        val sql = MysqlMigration.generate(model(int("a"), constraints = listOf("KEY by_a (a)")), model(int("a"), constraints = listOf("FULLTEXT KEY words (a)")))
        assertContains(sql, "\nALTER TABLE t DROP INDEX by_a;\n")
        assertContains(sql, "\nALTER TABLE t ADD FULLTEXT KEY words (a);\n")
    }

    @Test
    fun `the comment of a generated column stands behind its expression`() {
        val generated = Column("b", "b", "int", notNull = true, comment = "twice", rawConstraint = "GENERATED ALWAYS AS (a * 2) STORED")
        assertContains(MysqlDdlGenerator.generate(model(int("a"), generated)), "\tb int GENERATED ALWAYS AS (a * 2) STORED NOT NULL COMMENT 'twice'\n")
    }
}
