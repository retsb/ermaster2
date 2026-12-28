package org.ermaster2.mcp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.ermaster2.aiops.AiOpException
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Table
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DefaultSchemaToolTest {

    @TempDir
    lateinit var dir: Path

    @Test
    fun `the default schema is set, used by a script and removed again`() {
        val file = dir.resolve("shop.erm2")
        NativeFormat.write(Diagram(), file)
        val host = FileHost(file)
        fun call(name: String, json: String) = runBlocking {
            McpTools.tools.single { it.name == name }.run(host, McpTools.Args(Json.parseToJsonElement(json) as JsonObject))
        }
        call("set_default_schema", """{"schema": "sales"}""")
        call("import_ddl", """{"sql": "CREATE TABLE sales.customer (id int); CREATE TABLE public.log (id int);"}""")
        val d = NativeFormat.read(file)
        assertEquals("sales" to listOf(null, "public"), d.defaultSchema to d.tables.map { it.schema })
        call("set_default_schema", """{"schema": ""}""")
        assertEquals(null, NativeFormat.read(file).defaultSchema)
    }

    @Test
    fun `DDL uses the options stored in the model, those of the call come on top and are not stored`() {
        val file = dir.resolve("shop.erm2")
        val stored = DdlOptions(dropTables = true, comments = false)
        val table = Table("t1", "customer", Bounds(0, 0), comment = "Buyers", columns = listOf(Column("c1", "id", "int")))
        NativeFormat.write(Diagram(tables = listOf(table), exportOptions = stored), file)
        val host = FileHost(file)
        fun ddl(json: String) = runBlocking {
            McpTools.tools.single { it.name == "generate_ddl" }.run(host, McpTools.Args(Json.parseToJsonElement(json) as JsonObject)).toString()
        }
        assertEquals(true to false, ddl("{}").let { ("DROP TABLE" in it) to ("Buyers" in it) })
        assertEquals(false to false, ddl("""{"drop_tables": false}""").let { ("DROP TABLE" in it) to ("Buyers" in it) })
        assertEquals(stored, NativeFormat.read(file).exportOptions)
    }

    @Test
    fun `own SQL is created, changed, ordered, read and deleted`() {
        val file = dir.resolve("shop.erm2")
        NativeFormat.write(Diagram(), file)
        val host = FileHost(file)
        fun call(tool: String, json: String) = runBlocking {
            McpTools.tools.single { it.name == tool }.run(host, McpTools.Args(Json.parseToJsonElement(json) as JsonObject)).toString()
        }
        fun blocks() = NativeFormat.read(file).sqlBlocks.map { Triple(it.name, it.position, it.sql) }
        call("set_own_sql", """{"name": "mood", "sql": "CREATE TYPE mood AS ENUM ('ok')"}""")
        call("set_own_sql", """{"name": "rights", "sql": "GRANT a TO b", "position": "at_end"}""")
        call("set_own_sql", """{"name": "label", "sql": "CREATE DOMAIN label AS text", "before": "mood"}""")
        call("set_own_sql", """{"name": "Mood", "new_name": "state"}""")
        assertEquals(
            listOf(
                Triple("label", SqlPosition.BEFORE_TABLES, "CREATE DOMAIN label AS text"), Triple("state", SqlPosition.BEFORE_TABLES, "CREATE TYPE mood AS ENUM ('ok')"),
                Triple("rights", SqlPosition.AT_END, "GRANT a TO b"),
            ),
            blocks(),
        )
        assertTrue("- rights (at_end)" in call("get_model", "{}"))
        assertTrue("GRANT a TO b" in call("get_own_sql", """{"name": "rights"}"""))
        assertEquals(true to false, call("generate_ddl", "{}").contains("GRANT") to call("generate_ddl", """{"own_sql": false}""").contains("GRANT"))
        assertFailsWith<AiOpException> { call("set_own_sql", """{"name": "rights", "before": "label"}""") }
        assertFailsWith<AiOpException> { call("set_own_sql", """{"name": "new"}""") }
        assertFailsWith<AiOpException> { call("set_own_sql", """{"name": "rights", "position": "top"}""") }
        call("delete_own_sql", """{"names": ["label", "rights"]}""")
        assertEquals(listOf("state"), blocks().map { it.first })
    }

    @Test
    fun `extensions are set and emptied`() {
        val file = dir.resolve("shop.erm2")
        NativeFormat.write(Diagram(), file)
        val host = FileHost(file)
        fun call(json: String) = runBlocking {
            McpTools.tools.single { it.name == "set_extensions" }.run(host, McpTools.Args(Json.parseToJsonElement(json) as JsonObject))
        }
        call("""{"extensions": ["postgis"]}""")
        assertEquals(listOf("postgis"), NativeFormat.read(file).extensions)
        call("""{"extensions": []}""")
        assertEquals(emptyList(), NativeFormat.read(file).extensions)
    }
}
