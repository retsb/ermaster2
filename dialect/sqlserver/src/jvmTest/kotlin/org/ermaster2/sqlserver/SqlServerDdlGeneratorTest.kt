package org.ermaster2.sqlserver

import org.ermaster2.dbimport.DdlImporter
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
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SqlServerDdlGeneratorTest {

    @Test
    fun `the sample model gives the expected script`() {
        assertEquals(emptyList(), ModelCheck.check(SqlServerSamples.diagram).filter { it.isError }.map { it.message })
        val actual = SqlServerDdlGenerator.generate(SqlServerSamples.diagram, DdlOptions(dropTables = true))
        Files.createDirectories(Path.of("build/test-output"))
        Files.writeString(Path.of("build/test-output/sqlserver-features.sql"), actual)
        // Git on Windows checks the file out with CRLF
        val expected = javaClass.getResource("/sqlserver-features.sql")!!.readText().replace("\r\n", "\n")
        assertEquals(expected.trimEnd(), actual.trimEnd())
    }

    @Test
    fun `names are quoted only for reserved words and special characters, Unicode strings get N`() {
        val sql = SqlServerDdlGenerator.generate(SqlServerSamples.diagram)
        assertTrue("CREATE TABLE shop.customer\n" in sql, sql)
        assertTrue("\t\"Order\" int,\n" in sql && "\tvalue decimal(10,2),\n" in sql && "\tuid uniqueidentifier DEFAULT NEWID() NOT NULL,\n" in sql, sql)
        assertTrue("\tnick nvarchar(30) COLLATE Latin1_General_CS_AS DEFAULT N'Kunde ä',\n" in sql, sql)
        assertTrue("\tstatus varchar(10) DEFAULT 'new',\n" in sql, sql)
        assertTrue("@value = N'Customers\nof the shop – 顧客'" in sql, sql)
    }

    /** Before #254 the expression became the type, in lower case, and NOT NULL stood before AS. */
    @Test
    fun `computed columns keep their expression and have no type`() {
        val sql = "CREATE TABLE t (a int, b int, c AS (a*[b]) PERSISTED NOT NULL, d AS ([a]+[Order]) -- sum\n, e AS ISNULL('AW'+[dbo].[F](a), N'PERSISTED') PERSISTED NOT NULL UNIQUE, " +
            "f AS Node.GetLevel(), g AS CASE WHEN a IS NOT NULL THEN 1 ELSE NULL END /* why */ PERSISTED CONSTRAINT g_ck CHECK (g > 0));\n" +
            "CREATE TABLE p (persisted int, c AS persisted * 2, d AS persisted PERSISTED, e AS CASE WHEN persisted NOT IN (1, 2) THEN 1 END, f AS (persisted * 3) PERSISTED PRIMARY KEY);\n" +
            "ALTER TABLE t ADD h AS UPPER('x') COLLATE Latin1_General_BIN;"
        val d = DdlImporter.import(sql, Database.SQLSERVER).also { assertEquals(emptyList(), it.warnings) }.diagram
        assertEquals(listOf("", "AS (persisted * 2)", "AS (persisted) PERSISTED", "AS (CASE WHEN persisted NOT IN (1, 2) THEN 1 END)", "AS (persisted * 3) PERSISTED"), d.tables.single { it.name == "p" }.columns.map { it.rawConstraint })
        val computed = d.tables.single { it.name == "t" }.columns.drop(2)
        assertEquals(setOf(""), computed.map { it.type }.toSet())
        assertEquals(emptyList(), ModelCheck.check(d).filter { it.isError }.map { it.message })
        val lines = listOf(
            "c AS (a*b) PERSISTED NOT NULL", "d AS (a+\"Order\")", "e AS (ISNULL('AW'+dbo.F(a), N'PERSISTED')) PERSISTED NOT NULL UNIQUE", "f AS (Node.GetLevel())",
            "g AS (CASE WHEN a IS NOT NULL THEN 1 ELSE NULL END) PERSISTED", "h AS (UPPER('x') COLLATE Latin1_General_BIN)", "CONSTRAINT g_ck CHECK (g > 0)",
        )
        val export = SqlServerDdlGenerator.generate(d)
        assertTrue(lines.joinToString(",\n") { "\t$it" } in export, export)
        assertTrue("\tf AS (persisted * 3) PERSISTED NOT NULL,\n" in export, export)
        assertEquals(computed.map { it.rawConstraint }, DdlImporter.import(export, Database.SQLSERVER).diagram.tables.single { it.name == "t" }.columns.drop(2).map { it.rawConstraint })
        // a type the import from a database knows is not written, and makes no difference between two versions
        val typed = d.copy(tables = d.tables.map { t -> t.copy(columns = t.columns.map { if (it in computed) it.copy(type = "int") else it }) })
        assertEquals(export, SqlServerDdlGenerator.generate(typed))
        assertFalse("ALTER TABLE" in SqlServerMigration.generate(d, typed))
    }

    @Test
    fun `a nullable column says NULL where the type is NOT NULL by default`() {
        val columns = listOf(Column("a", "a", "sysname"), Column("b", "b", "sysname", notNull = true), Column("c", "c", "int"))
        val sql = SqlServerDdlGenerator.generate(Diagram(tables = listOf(Table("t", "t", Bounds(0, 0), columns = columns)), database = Database.SQLSERVER))
        assertTrue("\ta sysname NULL,\n\tb sysname NOT NULL,\n\tc int\n" in sql, sql)
    }

    @Test
    fun `schemas are created when missing, views start a batch`() {
        val sql = SqlServerDdlGenerator.generate(SqlServerSamples.diagram)
        assertTrue(sql.startsWith("SET ANSI_NULLS ON;\nSET QUOTED_IDENTIFIER ON;\nGO\n"), sql)
        assertTrue("IF SCHEMA_ID(N'shop') IS NULL EXEC(N'CREATE SCHEMA shop');" in sql, sql)
        assertTrue("CREATE SCHEMA" !in SqlServerDdlGenerator.generate(SqlServerSamples.diagram, DdlOptions(createSchemas = false)))
        assertTrue("GO\nCREATE VIEW shop.active_customer AS\nSELECT" in sql && "'active';\nGO\n" in sql, sql)
    }

    @Test
    fun `a clustered index makes the primary key nonclustered`() {
        val sql = SqlServerDdlGenerator.generate(SqlServerSamples.diagram)
        assertTrue("\tPRIMARY KEY NONCLUSTERED (id),\n" in sql, sql)
        assertTrue("CREATE CLUSTERED INDEX purchase_paid ON shop.purchase (paid);" in sql, sql)
        assertTrue("CONSTRAINT customer_pk PRIMARY KEY (id),\n" in sql, sql)
        assertTrue("CREATE INDEX customer_status ON shop.customer (status, created DESC) INCLUDE (born) WITH (fillfactor = 90);" in sql, sql)
        assertTrue("CREATE UNIQUE INDEX customer_nick ON shop.customer (nick) WHERE nick IS NOT NULL;" in sql, sql)
    }

    @Test
    fun `options leave out what they switch off`() {
        val sql = SqlServerDdlGenerator.generate(SqlServerSamples.diagram, DdlOptions(foreignKeys = false, indexes = false, comments = false))
        listOf("DROP ", "FOREIGN KEY", "CREATE INDEX", "CREATE UNIQUE INDEX", "sp_addextendedproperty").forEach { assertTrue(it !in sql, "$it in $sql") }
    }

    @Test
    fun `foreign keys get the actions SQL Server has`() {
        val parent = Table("t1", "parent", Bounds(0, 0), columns = listOf(Column("p1", "id", "int", primaryKey = true)))
        val child = Table("t2", "child", Bounds(0, 0), columns = listOf(Column("c1", "a", "int"), Column("c2", "b", "int")))
        val d = Diagram(
            tables = listOf(parent, child),
            relationships = listOf(
                Relationship("r1", "child_a", "t1", "t2", listOf(ColumnPair("c1", "p1")), onUpdate = ReferentialAction.RESTRICT, onDelete = ReferentialAction.SET_DEFAULT),
                Relationship("r2", "child_b", "t1", "t2", listOf(ColumnPair("c2", "p1")), onDelete = ReferentialAction.NO_ACTION),
            ),
            database = Database.SQLSERVER,
        )
        val sql = SqlServerDdlGenerator.generate(d)
        assertTrue("REFERENCES parent (id)\n\tON DELETE SET DEFAULT\n;" in sql && "RESTRICT" !in sql && "NO ACTION" !in sql, sql)
    }

    @Test
    fun `index expressions are left out and reported by the model check`() {
        val t = Table(
            "t1", "item", Bounds(0, 0),
            columns = listOf(Column("c1", "id", "int", primaryKey = true), Column("c2", "name", "nvarchar(20)")),
            indexes = listOf(Index("i1", "item_name", columns = listOf(IndexColumn(null, expression = "lower(name)"), IndexColumn("c2")))),
        )
        val d = Diagram(tables = listOf(t), database = Database.SQLSERVER)
        assertTrue("CREATE INDEX item_name ON item (name);" in SqlServerDdlGenerator.generate(d))
        assertEquals(listOf("Index item_name (item): Ausdrücke im Index gibt es in SQL Server nicht, wird beim Export ignoriert"), ModelCheck.check(d).map { it.message })
    }

    @Test
    fun `the SQL file import reads the export back`() {
        val sql = SqlServerDdlGenerator.generate(SqlServerSamples.diagram, DdlOptions(dropTables = true))
        assertEquals(Database.SQLSERVER, DdlImporter.guessDatabase(sql))
        val back = DdlImporter.import(sql, Database.SQLSERVER)
        assertEquals(emptyList(), back.warnings)
        assertEquals(sql, SqlServerDdlGenerator.generate(back.diagram, DdlOptions(dropTables = true)))
    }

    @Test
    fun `the SQL file import reads a script as SSMS writes it`() {
        val sql = javaClass.getResource("/ssms-script.sql")!!.readText()
        assertEquals(Database.SQLSERVER, DdlImporter.guessDatabase(sql))
        val back = DdlImporter.import(sql, Database.SQLSERVER)
        assertEquals(emptyList(), back.warnings)
        val customer = back.diagram.tables.single { it.name == "customer" }
        assertEquals("shop" to null, back.diagram.defaultSchema to customer.schema)
        assertEquals("Customers\nof the shop – 顧客", customer.comment.replace("\r\n", "\n"))
        assertEquals(
            listOf(
                "id bigint AUTOINCREMENT null", "email nvarchar(200) null null", "created datetime2 null Expression(sql=CURRENT_TIMESTAMP)",
                "status varchar(10) null Literal(value=new)", "Order int null null", "value decimal(10,2) null null",
                "active bit null Expression(sql=1)", "profile nvarchar(max) null null", "uid uniqueidentifier null Expression(sql=NEWID())",
                "nick nvarchar(30) null Literal(value=Kunde ä)", "born date null null", "photo varbinary(max) null null", "score float null null",
                "ratio real null null", "code char null Literal(value=x)",
            ),
            customer.columns.map { "${it.name} ${it.type} ${it.identity} ${it.default}" },
        )
        assertEquals(listOf("customer_status_known status='gone' OR status='active' OR status='new'"), customer.checkConstraints.map { "${it.name} ${it.expression}" })
        assertEquals(
            listOf("customer_nick unique=true where=nick IS NOT NULL with= -- ", "customer_status unique=false where=null with=fillfactor = 90 -- for the status list"),
            customer.indexes.sortedBy { it.name }.map { "${it.name} unique=${it.unique} where=${it.where} with=${it.options} -- ${it.comment}" },
        )
        val purchase = back.diagram.tables.single { it.name == "purchase" }
        assertEquals(listOf("purchase_paid clustered"), purchase.indexes.map { "${it.name} ${it.method}" })
        assertEquals(listOf("purchase_customer_amount nnd=true"), purchase.uniqueConstraints.map { "${it.name} nnd=${it.nullsNotDistinct}" })
        assertEquals("it's", back.diagram.tables.single { it.name == "tag" }.columns.last().name)
        assertEquals(
            listOf("purchase_customer CASCADE null", "purchase_tag SET_NULL CASCADE", "null null null"),
            back.diagram.relationships.map { "${it.name} ${it.onDelete} ${it.onUpdate}" },
        )
        val view = back.diagram.tables.single { it.isView }
        assertEquals("Who buys", view.comment)
        assertEquals(listOf("id the customer"), view.columns.map { "${it.name} ${it.comment}" })
    }
}
