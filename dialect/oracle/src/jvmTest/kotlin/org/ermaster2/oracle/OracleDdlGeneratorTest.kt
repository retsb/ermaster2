package org.ermaster2.oracle

import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OracleDdlGeneratorTest {

    @Test
    fun `the sample model gives the expected script`() {
        val actual = OracleDdlGenerator.generate(OracleSamples.diagram, DdlOptions(dropTables = true))
        // Git on Windows checks the file out with CRLF
        val expected = javaClass.getResource("/oracle-features.sql")!!.readText().replace("\r\n", "\n")
        assertEquals(expected.trimEnd(), actual.trimEnd())
    }

    @Test
    fun `lower-case names stay unquoted, others and reserved words are quoted`() {
        val sql = OracleDdlGenerator.generate(OracleSamples.diagram)
        assertTrue("CREATE TABLE shop.customer\n" in sql, sql)
        assertTrue("\t\"Order\" integer,\n" in sql && "\tvalue number(10,2),\n" in sql && "\t\"uid\" raw(16) DEFAULT SYS_GUID() NOT NULL,\n" in sql, sql)
    }

    @Test
    fun `schemas are users that must exist, the script does not create them`() {
        val sql = OracleDdlGenerator.generate(OracleSamples.diagram)
        assertTrue("-- In Oracle ist ein Schema ein Benutzer: diese Benutzer müssen schon bestehen\n-- shop\n" in sql, sql)
        assertTrue("CREATE SCHEMA" !in sql && "CREATE USER" !in sql, sql)
        val noSchema = Diagram(tables = listOf(Table("t1", "item", Bounds(0, 0), columns = listOf(Column("c1", "id", "number")))), database = Database.ORACLE)
        assertTrue("Schema" !in OracleDdlGenerator.generate(noSchema))
    }

    @Test
    fun `a line break in a schema name does not end the comment that lists it`() {
        val table = Table("t1", "item", Bounds(0, 0), schema = "a\nDROP TABLE x;", columns = listOf(Column("c1", "id", "number")))
        val sql = OracleDdlGenerator.generate(Diagram(tables = listOf(table), database = Database.ORACLE))
        assertTrue("-- \"a DROP TABLE x;\"\n" in sql, sql)
    }

    @Test
    fun `a foreign key into another schema grants the right to reference the parent`() {
        val parent = Table("t1", "branch", Bounds(0, 0), columns = listOf(Column("p1", "id", "number", primaryKey = true)))
        val child = Table("t2", "copy", Bounds(0, 0), schema = "lending", columns = listOf(Column("c1", "branch_id", "number")))
        val same = Table("t3", "loan", Bounds(0, 0), schema = "lending", columns = listOf(Column("c2", "copy_id", "number")))
        val d = Diagram(
            tables = listOf(parent, child.copy(columns = child.columns + Column("c0", "id", "number", primaryKey = true)), same),
            relationships = listOf(
                Relationship("r1", null, "t1", "t2", listOf(ColumnPair("c1", "p1"))),
                Relationship("r2", null, "t2", "t3", listOf(ColumnPair("c2", "c0"))),
            ),
            database = Database.ORACLE,
        )
        val sql = OracleDdlGenerator.generate(d)
        assertTrue("GRANT REFERENCES ON branch TO lending;\nALTER TABLE lending.copy\n" in sql, sql)
        assertEquals(1, Regex("GRANT ").findAll(sql).count(), "not within one schema")
    }

    @Test
    fun `options leave out what they switch off`() {
        val sql = OracleDdlGenerator.generate(OracleSamples.diagram, DdlOptions(foreignKeys = false, indexes = false, comments = false))
        listOf("DROP ", "FOREIGN KEY", "CREATE INDEX", "CREATE UNIQUE INDEX", "CREATE BITMAP INDEX", "COMMENT ON", "-- for the status list").forEach { assertTrue(it !in sql, "$it in $sql") }
    }

    @Test
    fun `foreign keys get ON DELETE CASCADE or SET NULL only`() {
        val parent = Table("t1", "parent", Bounds(0, 0), columns = listOf(Column("p1", "id", "number", primaryKey = true)))
        val child = Table("t2", "child", Bounds(0, 0), columns = listOf(Column("c1", "a", "number"), Column("c2", "b", "number"), Column("c3", "c", "number")))
        fun fk(id: String, column: String, onDelete: ReferentialAction?, onUpdate: ReferentialAction? = null) =
            Relationship(id, "child_$column", "t1", "t2", listOf(ColumnPair(column, "p1")), onUpdate = onUpdate, onDelete = onDelete)
        val d = Diagram(
            tables = listOf(parent, child),
            relationships = listOf(
                fk("r1", "c1", ReferentialAction.RESTRICT, onUpdate = ReferentialAction.CASCADE),
                fk("r2", "c2", ReferentialAction.SET_DEFAULT),
                fk("r3", "c3", ReferentialAction.NO_ACTION, onUpdate = ReferentialAction.NO_ACTION),
            ),
            database = Database.ORACLE,
        )
        val sql = OracleDdlGenerator.generate(d)
        assertTrue("ON UPDATE" !in sql && "ON DELETE" !in sql, sql)
        assertEquals(
            listOf(
                "Beziehung child → parent: ON DELETE RESTRICT gibt es in Oracle nicht, wird beim Export ignoriert",
                "Beziehung child → parent: ON UPDATE CASCADE gibt es in Oracle nicht, wird beim Export ignoriert",
                "Beziehung child → parent: ON DELETE SET DEFAULT gibt es in Oracle nicht, wird beim Export ignoriert",
            ),
            ModelCheck.check(d).map { it.message },
        )
    }

    @Test
    fun `an index goes into the schema of its table, its comment becomes a line comment`() {
        val sql = OracleDdlGenerator.generate(OracleSamples.diagram)
        assertTrue("-- for the status list\nCREATE INDEX shop.customer_status ON shop.customer (status, created DESC);" in sql, sql)
        assertTrue("CREATE UNIQUE INDEX shop.customer_nick_lower ON shop.customer (lower(nick));" in sql, sql)
        assertTrue("CREATE BITMAP INDEX shop.customer_active ON shop.customer (active);" in sql, sql)
        assertTrue("COMMENT ON INDEX" !in sql, sql)
    }

    @Test
    fun `what Oracle lacks is left out and reported by the model check`() {
        val t = Table(
            "t1", "item", Bounds(0, 0),
            columns = listOf(Column("c1", "id", "number", primaryKey = true), Column("c2", "name", "varchar2(20)", collation = "binary_ci"), Column("c3", "code", "varchar2(5)")),
            indexes = listOf(
                Index("i1", "item_partial", columns = listOf(IndexColumn("c2")), includeColumnIds = listOf("c3"), where = "code IS NOT NULL", options = "fillfactor = 90"),
                Index("i2", "item_code", unique = true, nullsNotDistinct = true, columns = listOf(IndexColumn("c3", operatorClass = "text_ops"))),
            ),
            uniqueConstraints = listOf(UniqueConstraint("u1", "item_name", listOf("c2", "c3"), nullsNotDistinct = true)),
        )
        val d = Diagram(tables = listOf(t), database = Database.ORACLE)
        val sql = OracleDdlGenerator.generate(d)
        assertTrue("\tname varchar2(20),\n" in sql, sql)
        assertTrue("CONSTRAINT item_name UNIQUE (name, code)\n" in sql, sql)
        assertTrue("CREATE INDEX item_partial ON item (name);" in sql && "CREATE UNIQUE INDEX item_code ON item (code);" in sql, sql)
        listOf("COLLATE", "INCLUDE", "WHERE", "WITH", "NULLS", "text_ops").forEach { assertTrue(it !in sql, "$it in $sql") }
        val messages = ModelCheck.check(d).map { it.message }
        listOf("INCLUDE", "WHERE", "Index-Optionen (WITH)", "COLLATE", "NULLS NOT DISTINCT", "Operator-Klassen").forEach { word -> assertTrue(messages.any { word in it }, "$word: $messages") }
    }
}
