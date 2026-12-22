package org.ermaster2.mcp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Diagram
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
