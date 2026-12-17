package org.ermaster2.mysql

import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import java.sql.Connection
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** MySQL: the long-term support version 8.4 and the newest version 9.7. */
class MysqlDatabaseTest : MysqlFamilyDatabaseTest(Database.MYSQL) {
    override val images = listOf("mysql:8.4", "mysql:9.7")
    override val passwordVariable = "MYSQL_ROOT_PASSWORD"
    override val dumpTool = "mysqldump"
    override val sample: Diagram = MysqlSamples.diagram

    override fun behavior(c: Connection, back: Diagram) {
        val purchase = back.tables.first { it.name == "purchase" }
        assertEquals("", purchase.rawOptions, "InnoDB is the default and stays out")
        assertEquals(ColumnDefault.Expression("0"), purchase.columns.first { it.name == "paid" }.default)
        val customer = back.tables.first { it.name == "customer" }
        assertEquals(ColumnDefault.Literal("none"), customer.columns.first { it.name == "note" }.default)
        assertEquals(ColumnDefault.Expression("upper(left(uuid(),8))"), customer.columns.first { it.name == "code" }.default)
        assertEquals("login, C:\\path's", customer.columns.first { it.name == "email" }.comment)

        // AUTO_INCREMENT, defaults, unsigned, check constraint, foreign keys, collations
        c.run("INSERT INTO customer (email) VALUES ('a@example.org')")
        assertEquals(listOf(mapOf("id" to 1L, "status" to "new", "kind" to "private")), c.rows("SELECT id, status, kind FROM customer"))
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email, status) VALUES ('b@example.org', 'odd')") }
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email, score) VALUES ('c@example.org', -1)") }
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email, kind) VALUES ('d@example.org', 'other')") }
        // the expression index on lower(email) is unique, the column itself compares exactly (utf8mb4_bin)
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email) VALUES ('A@EXAMPLE.ORG')") }
        c.run("INSERT INTO purchase (customer_id, amount) VALUES (1, 9.5)")
        // amount set: MySQL 9.7 does not check the foreign key if the index it uses (customer_id, amount) holds a NULL
        assertFailsWith<SQLException> { c.run("INSERT INTO purchase (customer_id, amount) VALUES (42, 1)") }
        // MySQL does not cascade updates within the same table (self relationship), deletes it does
        c.run("INSERT INTO tag (name) VALUES ('a'); INSERT INTO tag (name, parent) VALUES ('b', 'a'); DELETE FROM tag WHERE name = 'a'")
        assertEquals(listOf(mapOf("parent" to null)), c.rows("SELECT parent FROM tag WHERE name = 'b'"))
        c.run("DELETE FROM customer")
        assertEquals(listOf(mapOf("n" to 0L)), c.rows("SELECT count(*) AS n FROM purchase"))
    }
}
