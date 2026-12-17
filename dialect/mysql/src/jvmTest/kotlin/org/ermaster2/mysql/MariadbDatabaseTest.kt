package org.ermaster2.mysql

import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import java.sql.Connection
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** MariaDB: the oldest maintained long-term support version 10.11 and the newest version 13.1. */
class MariadbDatabaseTest : MysqlFamilyDatabaseTest(Database.MARIADB) {
    override val images = listOf("mariadb:10.11", "mariadb:13.1")
    override val passwordVariable = "MARIADB_ROOT_PASSWORD"
    override val dumpTool = "mariadb-dump"
    override val sample: Diagram = MariadbSamples.diagram
    // MariaDB counts float and double among the types with AUTO_INCREMENT too
    override val autoIncrementAlsoOn = setOf("boolean", "float", "double")
    // vector came with MariaDB 11.7
    override val newerTypes = setOf("vector")
    // MariaDB takes geometry(4326)
    override val refusedTypes = listOf("varchar", "varbinary", "text unsigned", "enum(1, 2)", "int character set ascii", "json(5)")
    override val uuidType = "uuid"
    override val sslMode = "disable"

    override fun behavior(c: Connection, back: Diagram) {
        val customer = back.tables.first { it.name == "customer" }
        assertEquals(ColumnDefault.Literal("none"), customer.columns.first { it.name == "note" }.default)
        assertEquals("login, C:\\path's", customer.columns.first { it.name == "email" }.comment)
        val document = back.tables.first { it.name == "document" }
        assertEquals(listOf("uuid", "bigint", "inet6", "text", "json", "int"), document.columns.map { it.type })
        assertEquals(ColumnDefault.Literal("{}"), document.columns.first { it.name == "data" }.default)

        // AUTO_INCREMENT, defaults, unsigned, check constraint, enum, foreign keys
        c.run("INSERT INTO customer (email) VALUES ('a@example.org')")
        assertEquals(listOf(mapOf("id" to 1L, "status" to "new", "kind" to "private")), c.rows("SELECT id, status, kind FROM customer"))
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email, status) VALUES ('b@example.org', 'odd')") }
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email, score) VALUES ('c@example.org', -1)") }
        assertFailsWith<SQLException> { c.run("INSERT INTO customer (email, kind) VALUES ('d@example.org', 'other')") }
        c.run("INSERT INTO purchase (customer_id, amount) VALUES (1, 9.5)")
        assertFailsWith<SQLException> { c.run("INSERT INTO purchase (customer_id, amount) VALUES (42, 1)") }
        c.run("INSERT INTO tag (name) VALUES ('a'); INSERT INTO tag (name, parent) VALUES ('b', 'a'); DELETE FROM tag WHERE name = 'a'")
        assertEquals(listOf(mapOf("parent" to null)), c.rows("SELECT parent FROM tag WHERE name = 'b'"))

        // uuid default, inet6, json check, column check, unique over TEXT, system versioning
        c.run("INSERT INTO document (customer_id, address, body) VALUES (1, '2001:db8::1', 'hello')")
        assertEquals(36, (c.rows("SELECT CAST(id AS CHAR) AS id FROM document").single()["id"] as String).length)
        assertFailsWith<SQLException> { c.run("INSERT INTO document (body) VALUES ('hello')") }
        assertFailsWith<SQLException> { c.run("INSERT INTO document (body, data) VALUES ('x', '{')") }
        assertFailsWith<SQLException> { c.run("INSERT INTO document (body, pages) VALUES ('y', 0)") }
        assertFailsWith<SQLException> { c.run("INSERT INTO document (body, address) VALUES ('z', 'no address')") }
        c.run("UPDATE document SET pages = 2")
        assertEquals(listOf(mapOf("n" to 2L)), c.rows("SELECT count(*) AS n FROM document FOR SYSTEM_TIME ALL"))
        c.run("DELETE FROM customer")
        assertEquals(listOf(mapOf("n" to 0L)), c.rows("SELECT count(*) AS n FROM purchase"))
        assertEquals(listOf(mapOf("customer_id" to null)), c.rows("SELECT customer_id FROM document"))
    }
}
