package org.ermaster2.mcp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.ermaster2.aiops.AiOpException
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConvertModelToolTest {

    @TempDir
    lateinit var dir: Path

    private val shop = Diagram(
        tables = listOf(
            Table(
                "t1", "customer", Bounds(0, 0), schema = "shop",
                columns = listOf(
                    Column("c1", "id", "bigserial", notNull = true, primaryKey = true),
                    Column("c2", "created", "timestamptz", notNull = true),
                    Column("c3", "profile", "text"),
                ),
                indexes = listOf(Index("i1", "customer_profile", method = "gin", columns = listOf(IndexColumn("c3")))),
            ),
        ),
        database = Database.POSTGRESQL,
    )

    private val tool = McpTools.tools.single { it.name == "convert_model" }

    private fun call(host: ModelHost, json: String): String = runBlocking { tool.run(host, McpTools.Args(Json.parseToJsonElement(json) as JsonObject)) }

    private fun host(): FileHost {
        val file = dir.resolve("shop-postgresql.erm2")
        NativeFormat.write(shop, file)
        return FileHost(file)
    }

    @Test
    fun `a dry run reports and writes nothing`() {
        val answer = call(host(), """{"database": "mysql", "dry_run": true}""")
        assertEquals(
            """
            Dry run for MySQL, nothing written.
            Choices (pass "choices": {rule: number} to change them; * = used):
            - timestamptz: timestamptz, 1 column(s): 0 = datetime (the time zone is not stored) *; 1 = timestamp (converted to UTC, only points in time up to 2038)
            - text: text, 1 column(s): 0 = longtext (up to 4 GB) *; 1 = mediumtext (up to 16 MB); 2 = text (up to 64 KB)
            Removed (2):
            - Table customer: schema shop removed
            - Table customer: index customer_profile removed (MySQL has no method gin)
            Changed (1):
            - Column customer.created: timestamptz → datetime (the time zone is not stored)
            """.trimIndent(),
            answer,
        )
        assertFalse(Files.exists(dir.resolve("shop-mysql.erm2")))
    }

    @Test
    fun `the copy is saved next to the model with the choices, the model stays`() {
        val host = host()
        val answer = call(host, """{"database": "mysql", "choices": {"text": 2}}""")
        val file = dir.resolve("shop-mysql.erm2")
        assertTrue(answer.startsWith("Saved the model for MySQL to $file; the open model is unchanged."), answer)
        val saved = NativeFormat.read(file)
        assertEquals(Database.MYSQL, saved.database)
        assertEquals(listOf("bigint", "datetime", "text"), saved.tables.single().columns.map { it.type })
        assertEquals(Identity.AUTOINCREMENT, saved.tables.single().columns[0].identity)
        assertEquals(Database.POSTGRESQL, NativeFormat.read(dir.resolve("shop-postgresql.erm2")).database)
        assertEquals(dir.resolve("shop-postgresql.erm2"), host.path)

        // an existing file is replaced only on request
        val refused = assertFailsWith<AiOpException> { call(host, """{"database": "mysql"}""") }
        assertEquals("$file exists already; pass overwrite: true or another path.", refused.message)
        call(host, """{"database": "mysql", "overwrite": true}""")
        assertEquals("longtext", NativeFormat.read(file).tables.single().columns[2].type)
    }

    @Test
    fun `paths and databases are checked`() {
        val host = host()
        call(host, """{"database": "sqlite", "path": "out/lite.erm2"}""")
        assertEquals(Database.SQLITE, NativeFormat.read(dir.resolve("out/lite.erm2")).database)
        assertEquals("The model is already for PostgreSQL; pick another database.",
            assertFailsWith<AiOpException> { call(host, """{"database": "postgresql"}""") }.message)
        assertEquals("The model for MySQL needs a file of its own; ${dir.resolve("shop-postgresql.erm2")} is the open model.",
            assertFailsWith<AiOpException> { call(host, """{"database": "mysql", "path": "shop-postgresql.erm2"}""") }.message)
        assertTrue(assertFailsWith<AiOpException> { call(host, """{"database": "mysql", "path": "x.sql"}""") }.message!!.startsWith("The new file must end in .erm2"))
        assertTrue(assertFailsWith<IllegalArgumentException> { call(host, """{"database": "oracle"}""") }.message!!.startsWith("Unknown database \"oracle\""))
        assertEquals("\"choices\": \"text\" must be a whole number.",
            assertFailsWith<IllegalArgumentException> { call(host, """{"database": "mysql", "choices": {"text": "big"}}""") }.message)
    }

    @Test
    fun `a model without a file needs a path`() {
        val memory = object : ModelHost {
            override suspend fun name() = "untitled"
            override suspend fun <T> read(block: (Diagram) -> T): T = block(shop)
            override suspend fun change(block: (Diagram) -> org.ermaster2.aiops.OpResult): String = error("not used")
        }
        assertEquals("The model has no file yet; give path for the new file.",
            assertFailsWith<AiOpException> { call(memory, """{"database": "mysql"}""") }.message)
        val target = dir.resolve("memory-mysql.erm2")
        // a JSON string: Windows paths have backslashes
        call(memory, """{"database": "mysql", "path": ${JsonPrimitive(target.toString())}}""")
        assertTrue(Files.exists(target))
    }
}
