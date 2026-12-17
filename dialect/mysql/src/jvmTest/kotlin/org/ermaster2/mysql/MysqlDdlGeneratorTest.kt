package org.ermaster2.mysql

import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.model.Bounds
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Model with the MySQL features; also used by [MysqlDatabaseTest]. */
internal object MysqlSamples {
    val customer = Table(
        "t1", "customer", Bounds(0, 0), comment = "Customers\nof the shop",
        columns = listOf(
            Column("c1", "id", "bigint", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
            Column("c2", "email", "varchar(255)", notNull = true, unique = true, collation = "utf8mb4_bin", comment = "login, C:\\path's"),
            Column("c3", "created", "datetime", default = ColumnDefault.Expression("CURRENT_TIMESTAMP")),
            Column("c4", "status", "varchar(10)", default = ColumnDefault.Literal("new")),
            Column("c5", "Order", "int"),
            Column("c6", "note", "text", default = ColumnDefault.Literal("none")),
            Column("c7", "score", "decimal(10,2) unsigned", default = ColumnDefault.Expression("0")),
            Column("c8", "kind", "enum('private','business')", notNull = true, default = ColumnDefault.Literal("private")),
            Column("c9", "code", "char(8)", default = ColumnDefault.Expression("upper(left(uuid(), 8))")),
        ),
        indexes = listOf(
            Index("i1", "customer_status", comment = "for the status list", columns = listOf(IndexColumn("c4"), IndexColumn("c3", descending = true))),
            Index("i2", "customer_lower_email", unique = true, columns = listOf(IndexColumn(null, expression = "lower(email)"))),
            Index("i3", "customer_note", method = "fulltext", columns = listOf(IndexColumn("c6"))),
        ),
        checkConstraints = listOf(CheckConstraint("k1", "status_known", "status IN ('new', 'active', 'gone')")),
    )
    val order = Table(
        "t2", "purchase", Bounds(300, 0),
        columns = listOf(
            Column("o1", "id", "int unsigned", notNull = true, primaryKey = true, identity = Identity.AUTOINCREMENT),
            Column("o2", "customer_id", "bigint", notNull = true),
            Column("o3", "amount", "decimal(10,2)"),
            Column("o4", "voucher", "varchar(20)", unique = true, uniqueName = "purchase_voucher"),
            Column("o5", "paid", "boolean", notNull = true, default = ColumnDefault.Expression("FALSE")),
        ),
        uniqueConstraints = listOf(UniqueConstraint("u1", "purchase_customer_amount", listOf("o2", "o3"))),
        rawOptions = "ENGINE = InnoDB",
    )
    val tag = Table(
        "t3", "tag", Bounds(600, 0),
        columns = listOf(Column("g1", "name", "varchar(50)", notNull = true, primaryKey = true), Column("g2", "parent", "varchar(50)")),
    )
    val view = Table(
        "v1", "active_customer", Bounds(0, 300),
        view = ViewDefinition("SELECT c.id, c.email, lower(c.status), c.score AS points FROM customer c WHERE c.status = 'active'"),
    )
    val diagram = Diagram(
        tables = listOf(customer, order, tag, view),
        relationships = listOf(
            Relationship("r1", "purchase_customer", "t1", "t2", listOf(ColumnPair("o2", "c1")), onDelete = ReferentialAction.CASCADE),
            Relationship("r2", null, "t3", "t3", listOf(ColumnPair("g2", "g1")), onUpdate = ReferentialAction.CASCADE, onDelete = ReferentialAction.SET_NULL),
        ),
        database = Database.MYSQL,
    )
}

class MysqlDdlGeneratorTest {

    private val sql = MysqlDdlGenerator.generate(MysqlSamples.diagram).also {
        java.nio.file.Files.createDirectories(java.nio.file.Path.of("build/test-output/sql/mysql")); java.nio.file.Files.writeString(java.nio.file.Path.of("build/test-output/sql/mysql/features-preview.sql"), MysqlDdlGenerator.generate(MysqlSamples.diagram, DdlOptions(dropTables = true)))
    }

    @Test
    fun `tables carry keys, comments and AUTO_INCREMENT`() {
        assertTrue(
            """
            CREATE TABLE customer
            (
            	id bigint NOT NULL AUTO_INCREMENT,
            	email varchar(255) COLLATE utf8mb4_bin NOT NULL UNIQUE COMMENT 'login, C:\\path''s',
            	created datetime DEFAULT CURRENT_TIMESTAMP,
            	status varchar(10) DEFAULT 'new',
            	`Order` int,
            	note text DEFAULT ('none'),
            	score decimal(10,2) unsigned DEFAULT 0,
            	kind enum('private','business') NOT NULL DEFAULT 'private',
            	code char(8) DEFAULT (upper(left(uuid(), 8))),
            	PRIMARY KEY (id),
            	CONSTRAINT status_known CHECK (status IN ('new', 'active', 'gone'))
            ) COMMENT = 'Customers
            of the shop';
            """.trimIndent() in sql, sql,
        )
        assertTrue(
            """
            CREATE TABLE purchase
            (
            	id int unsigned NOT NULL AUTO_INCREMENT,
            	customer_id bigint NOT NULL,
            	amount decimal(10,2),
            	voucher varchar(20),
            	paid boolean NOT NULL DEFAULT FALSE,
            	PRIMARY KEY (id),
            	CONSTRAINT purchase_voucher UNIQUE (voucher),
            	CONSTRAINT purchase_customer_amount UNIQUE (customer_id, amount)
            ) ENGINE = InnoDB;
            """.trimIndent() in sql, sql,
        )
    }

    @Test
    fun `indexes come before the foreign keys, views last`() {
        assertTrue("CREATE INDEX customer_status ON customer (status, created DESC) COMMENT 'for the status list';" in sql, sql)
        assertTrue("CREATE UNIQUE INDEX customer_lower_email ON customer ((lower(email)));" in sql, sql)
        assertTrue("CREATE FULLTEXT INDEX customer_note ON customer (note);" in sql, sql)
        assertTrue("ALTER TABLE purchase\n\tADD CONSTRAINT purchase_customer FOREIGN KEY (customer_id)\n\tREFERENCES customer (id)\n\tON DELETE CASCADE\n;" in sql, sql)
        assertTrue("ALTER TABLE tag\n\tADD FOREIGN KEY (parent)\n\tREFERENCES tag (name)\n\tON UPDATE CASCADE\n\tON DELETE SET NULL\n;" in sql, sql)
        assertTrue(sql.indexOf("/* Indizes */") < sql.indexOf("/* Fremdschlüssel */") && sql.indexOf("/* Fremdschlüssel */") < sql.indexOf("/* Views */"), sql)
        assertTrue("CREATE VIEW active_customer AS\nSELECT c.id" in sql, sql)
    }

    @Test
    fun `dropping switches off foreign key checks, so that the order does not matter`() {
        val drop = MysqlDdlGenerator.generate(MysqlSamples.diagram, DdlOptions(dropTables = true))
        assertTrue(
            "DROP VIEW IF EXISTS active_customer;\nSET FOREIGN_KEY_CHECKS = 0;\nDROP TABLE IF EXISTS tag;\nDROP TABLE IF EXISTS purchase;\n" +
                "DROP TABLE IF EXISTS customer;\nSET FOREIGN_KEY_CHECKS = 1;" in drop, drop,
        )
    }

    @Test
    fun `options leave out comments, indexes and foreign keys`() {
        val bare = MysqlDdlGenerator.generate(MysqlSamples.diagram, DdlOptions(comments = false, indexes = false, foreignKeys = false))
        listOf("COMMENT", "CREATE INDEX", "FOREIGN KEY").forEach { assertTrue(it !in bare, it) }
    }

    @Test
    fun `what MySQL cannot do is left out of the DDL`() {
        val t = MysqlSamples.tag.copy(
            primaryKeyName = "tag_pk",
            indexes = listOf(Index("i9", "tag_parent", columns = listOf(IndexColumn("g2")), where = "parent IS NOT NULL", includeColumnIds = listOf("g1"))),
        )
        val d = Diagram(tables = listOf(t), relationships = listOf(Relationship("r9", null, "t3", "t3", listOf(ColumnPair("g2", "g1")), onDelete = ReferentialAction.SET_DEFAULT)), database = Database.MYSQL)
        val out = MysqlDdlGenerator.generate(d)
        assertTrue("\tPRIMARY KEY (name)\n" in out, out)
        assertTrue("CREATE INDEX tag_parent ON tag (parent);" in out, out)
        assertTrue("SET DEFAULT" !in out, out)
        assertEquals(
            listOf(
                "Tabelle tag: einen Namen für den Primärschlüssel (tag_pk) gibt es in MySQL nicht, wird beim Export ignoriert",
                "Index tag_parent (tag): INCLUDE gibt es in MySQL nicht, wird beim Export ignoriert",
                "Index tag_parent (tag): WHERE gibt es in MySQL nicht, wird beim Export ignoriert",
                "Beziehung tag → tag: ON DELETE SET DEFAULT gibt es in MySQL nicht, wird beim Export ignoriert",
            ),
            ModelCheck.check(d).map { it.message },
        )
    }

    @Test
    fun `the sample model passes the model check`() {
        assertEquals(
            listOf("Spalte customer.Order: Name muss in SQL in Anführungszeichen stehen (Großbuchstaben, Sonderzeichen oder reserviertes Wort)"),
            ModelCheck.check(MysqlSamples.diagram).map { it.message },
        )
    }
}
