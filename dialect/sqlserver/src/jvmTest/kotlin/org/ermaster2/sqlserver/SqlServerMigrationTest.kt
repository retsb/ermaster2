package org.ermaster2.sqlserver

import org.ermaster2.edit.SchemaDiff
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class SqlServerMigrationTest {
    @Test
    fun `what may change values is commented out`() {
        for ((from, to) in listOf("int" to "bigint", "varchar(10)" to "nvarchar(10)", "varchar(10)" to "varchar(max)", "char(5)" to "varchar(5)", "decimal(5,2)" to "decimal(7,3)", "int" to "decimal(10)", "datetime2(3)" to "datetime2", "date" to "datetime2(0)", "real" to "float", "integer" to "int")) assertTrue(SqlServerTypes.widens(from, to), "$from → $to")
        for ((from, to) in listOf("bigint" to "int", "nvarchar(10)" to "varchar(10)", "varchar(max)" to "varchar(8000)", "decimal(5,2)" to "decimal(5,1)", "int" to "decimal(9)", "datetime2" to "datetime", "datetime2" to "date", "datetime" to "datetime2(3)", "int" to "real", "bigint" to "float", "float" to "real", "varchar" to "int", "int" to "varchar(20)", "binary(2)" to "binary(4)")) assertFalse(SqlServerTypes.widens(from, to), "$from → $to")
    }

    private fun table(vararg columns: Column) = Diagram(database = Database.SQLSERVER, tables = listOf(Table("t", "t", Bounds(0, 0), columns = columns.toList())))

    @Test
    fun `a computed column that becomes ordinary does not lose values without a word`() {
        fun model(type: String, expression: String) = Diagram(database = Database.SQLSERVER, tables = listOf(Table("t", "t", Bounds(0, 0), columns = listOf(Column("n", "n", "int"), Column("g", "g", type, rawConstraint = expression)))))
        val known = SqlServerMigration.generate(model("decimal(10,2)", "AS (n * 1.25)"), model("int", ""))
        assertTrue("ADD migration_tmp decimal(10,2) NULL;" in known && "-- ALTER TABLE t ALTER COLUMN g int NULL;" in known, known)
        val unknown = SqlServerMigration.generate(model("", "AS (n * 1.25)"), model("int", ""))
        assertTrue("ADD migration_tmp int NULL;" in unknown && "Das Modell kennt den Typ dieser berechneten Spalte nicht" in unknown, unknown)
        fun numbered(d: Diagram, identity: Identity?) = d.copy(tables = d.tables.map { t -> t.copy(columns = listOf(Column("id", "id", "int", notNull = true, identity = identity)) + t.columns) })
        val copied = SqlServerMigration.generate(numbered(model("", "AS (n * 1.25)"), Identity.AUTOINCREMENT), numbered(model("int", ""), null))
        assertTrue("INSERT INTO t (id, n, g)" in copied && "Das Modell kennt den Typ" in copied, copied)
        assertEquals(emptyList(), SchemaDiff.of(model("", "AS (n * 2)"), model("int", "AS (n * 2)")).changes)
    }

    @Test
    fun `every batch is guarded, also in own SQL`() {
        val own = SqlBlock("s", "own", SqlPosition.AT_END, "EXEC a;\nGO\nEXEC b;")
        val script = SqlServerMigration.generate(table(Column("a", "a", "int")), table(Column("a", "b", "int"), Column("c", "c", "int")).copy(sqlBlocks = listOf(own)))
        assertTrue("BEGIN TRANSACTION;" in script && script.trimEnd().endsWith("IF @@TRANCOUNT > 0 COMMIT TRANSACTION;\nGO\nSET NOEXEC OFF;\nSET XACT_ABORT OFF;\nGO"), script)
        val guard = "GO\nIF @@ERROR <> 0 AND @@TRANCOUNT > 0 ROLLBACK TRANSACTION;\nIF @@TRANCOUNT = 0 SET NOEXEC ON;\nGO"
        assertTrue("EXEC a;\n$guard\nEXEC b;" in script, script)
        assertTrue("EXEC @failed1 = sp_rename N't.a', N'b', N'COLUMN'; IF @failed1 <> 0 THROW 50000" in script, script)
    }

    @Test
    fun `own SQL with many batches is written fast`() {
        val own = SqlBlock("s", "own", SqlPosition.AT_END, "CREATE PROC p AS SELECT 1\nGO\n".repeat(60_000))
        val time = measureTime { SqlServerMigration.generate(table(), table().copy(sqlBlocks = listOf(own))) }
        // well below two seconds here; quadratic it took more than a minute
        assertTrue(time < 15.seconds, "$time")
    }

    @Test
    fun `a new identity copies the table, a changed type drops the default`() {
        val id = Column("id", "id", "int", notNull = true, primaryKey = true)
        val copy = SqlServerMigration.generate(table(id), table(id.copy(identity = Identity.AUTOINCREMENT)))
        val old = Regex("migration_old_1_[0-9a-f]+").find(copy)?.value
        assertTrue("SET IDENTITY_INSERT t ON;\nINSERT INTO t (id) SELECT id FROM $old;\nSET IDENTITY_INSERT t OFF;" in copy && "-- DROP TABLE $old;" in copy && "Trigger" in copy, copy)
        val n = Column("n", "n", "int", default = ColumnDefault.Expression("5"))
        val type = SqlServerMigration.generate(table(n), table(n.copy(type = "bigint")))
        assertTrue(type.indexOf("sys.default_constraints") in 0..type.indexOf("ALTER TABLE t ALTER COLUMN n bigint NULL;") && "ALTER TABLE t ADD DEFAULT 5 FOR n;" in type, type)
    }

    @Test
    fun `free text in the way of a type is named`() {
        val x = Column("x", "x", "int", rawConstraint = "CONSTRAINT df_x DEFAULT 5")
        assertTrue("Die Spalte x hat den Zusatz CONSTRAINT df_x DEFAULT 5." in SqlServerMigration.generate(table(x), table(x.copy(type = "bigint"))))
        val reference = x.copy(rawConstraint = "REFERENCES p (id) ON DELETE SET DEFAULT")
        assertFalse("sys.default_constraints" in SqlServerMigration.generate(table(reference, Column("y", "y", "int")), table(Column("y", "y", "int"))))
        assertTrue("sys.default_constraints" in SqlServerMigration.generate(table(x, Column("y", "y", "int")), table(Column("y", "y", "int"))))
    }
}
