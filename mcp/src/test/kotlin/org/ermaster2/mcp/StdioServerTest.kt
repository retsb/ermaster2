package org.ermaster2.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.format.write
import org.ermaster2.model.Database
import org.junit.jupiter.api.io.TempDir
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StdioServerTest {

    @TempDir
    lateinit var dir: Path

    // the client's ends of stdin and stdout
    private val toServer = PipedOutputStream()
    private val fromServer = PipedInputStream()
    private val serverIn = PipedInputStream(toServer)
    private val serverOut = PipedOutputStream(fromServer)
    private val reader = BufferedReader(InputStreamReader(fromServer))
    private var nextId = 1
    private var server: Thread? = null

    private fun start(vararg args: String) {
        server = thread(isDaemon = true) { StdioServer.run(args.toList(), serverIn, serverOut) }
        rpc("initialize", """{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""")
        send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
    }

    @AfterTest
    fun stop() {
        toServer.close()
        server?.join(5000)
    }

    private fun send(line: String) {
        toServer.write((line + "\n").toByteArray())
        toServer.flush()
    }

    private fun rpc(method: String, params: String = "{}"): JsonObject {
        val id = nextId++
        send("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""")
        while (true) {
            val message = Json.parseToJsonElement(reader.readLine() ?: error("server closed")).jsonObject
            if (message["id"]?.jsonPrimitive?.int == id) return message
        }
    }

    private fun call(tool: String, arguments: String = "{}"): Pair<String, Boolean> {
        val result = rpc("tools/call", """{"name":"$tool","arguments":$arguments}""")["result"]!!.jsonObject
        val text = result["content"]!!.jsonArray.joinToString("\n") { it.jsonObject["text"]!!.jsonPrimitive.content }
        return text to (result["isError"]?.jsonPrimitive?.boolean ?: false)
    }

    private fun json(path: Path) = path.toString().replace("\\", "\\\\")

    @Test
    fun `a new model is saved with every change`() {
        start()
        val tools = rpc("tools/list")["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("open_model", "new_model") + McpTools.tools.map { it.name }, tools)
        val (none, noneError) = call("get_model")
        assertTrue(noneError)
        assertEquals("No model is open; use open_model or new_model first.", none)

        val file = dir.resolve("models/shop.erm2")
        val (created, error) = call("new_model", """{"path":"${json(file)}","database":"sqlite"}""")
        assertEquals(false, error, created)
        assertEquals("Created $file. Database: SQLite.", created)
        call("add_table", """{"name":"customer","columns":[{"name":"id","type":"integer","primary_key":true}]}""")
        val saved = NativeFormat.read(file)
        assertEquals(Database.SQLITE, saved.database)
        assertEquals(listOf("customer"), saved.tables.map { it.name })
        assertTrue(call("new_model", """{"path":"${json(file)}","database":"sqlite"}""").second, "an existing file is not overwritten")
    }

    @Test
    fun `the file given at start is read anew for every call`() {
        val file = dir.resolve("shop.erm2")
        NativeFormat.write(org.ermaster2.model.Diagram(), file)
        start(file.toString())
        call("add_table", """{"name":"customer","columns":[{"name":"id","type":"bigint","primary_key":true}]}""")
        // meanwhile the app (or a person) changes the file: the next change keeps that
        val outside = NativeFormat.read(file).let { d -> d.copy(tables = d.tables.map { it.copy(comment = "from the app") }) }
        NativeFormat.write(outside, file)
        call("add_table", """{"name":"orders","columns":[{"name":"id","type":"bigint","primary_key":true}]}""")
        val saved = NativeFormat.read(file)
        assertEquals(listOf("customer", "orders"), saved.tables.map { it.name })
        assertEquals("from the app", saved.tables.first().comment)
        assertContains(call("get_model").first, "Model: $file")
    }

    @Test
    fun `only erm2 files are opened`() {
        start()
        val (erm, ermError) = call("open_model", """{"path":"${json(dir.resolve("old.erm"))}"}""")
        assertTrue(ermError)
        assertContains(erm, "Only .erm2 files can be edited here")
        val (missing, missingError) = call("open_model", """{"path":"${json(dir.resolve("nope.erm2"))}"}""")
        assertTrue(missingError)
        assertContains(missing, "There is no file")
        Files.writeString(dir.resolve("broken.erm2"), "{")
        assertTrue(call("open_model", """{"path":"${json(dir.resolve("broken.erm2"))}"}""").second)
    }
}
