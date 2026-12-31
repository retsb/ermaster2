package org.ermaster2.app

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.ermaster2.aiops.OpResult
import org.ermaster2.mcp.McpTools
import org.ermaster2.mcp.ModelHost
import org.ermaster2.model.Diagram
import java.net.BindException
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class McpServerTest {

    /** Model in memory instead of the app's editor. */
    private class MemoryHost : ModelHost {
        var diagram = Diagram()
        private val lock = Mutex()
        override suspend fun name() = "test.erm2"
        override suspend fun <T> read(block: (Diagram) -> T): T = lock.withLock { block(diagram) }
        override suspend fun change(block: (Diagram) -> OpResult): String = lock.withLock {
            val result = block(diagram)
            diagram = result.diagram
            result.message
        }
    }

    private val host = MemoryHost()
    private val token = McpServer.newToken()
    private val port = ServerSocket(0).use { it.localPort }
    private val server = McpServer(host, port, token).also { it.start() }
    private val http = HttpClient.newHttpClient()
    private var nextId = 1

    @AfterTest
    fun stop() = server.stop()

    private fun post(body: String, auth: String? = "Bearer $token"): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI(server.url))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .apply { if (auth != null) header("Authorization", auth) }
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun rpc(method: String, params: String = "{}"): JsonObject {
        val response = post("""{"jsonrpc":"2.0","id":${nextId++},"method":"$method","params":$params}""")
        assertEquals(200, response.statusCode(), response.body())
        return Json.parseToJsonElement(response.body()).jsonObject
    }

    private fun call(tool: String, arguments: String = "{}"): Pair<String, Boolean> {
        val result = rpc("tools/call", """{"name":"$tool","arguments":$arguments}""")["result"]!!.jsonObject
        val text = result["content"]!!.jsonArray.joinToString("\n") { it.jsonObject["text"]!!.jsonPrimitive.content }
        return text to (result["isError"]?.jsonPrimitive?.boolean ?: false)
    }

    private fun initialize() = rpc(
        "initialize",
        """{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""",
    )

    @Test
    fun `requests without the right token are refused`() {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}"""
        assertEquals(401, post(body, auth = null).statusCode())
        assertEquals(401, post(body, auth = "Bearer wrong").statusCode())
        // refused also means not carried out
        val change = """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"add_table","arguments":{"name":"customer","columns":[]}}}"""
        listOf(null, "Bearer wrong", "Bearer ", token).forEach { assertEquals(401, post(change, auth = it).statusCode()) }
        assertEquals(Diagram(), host.diagram)
    }

    /** A page in the browser could reach the port under a name of its own (DNS rebinding); the SDK refuses that. */
    @Test
    fun `requests to another host name are refused`() {
        Socket("127.0.0.1", port).use { socket ->
            val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}"""
            socket.getOutputStream().write(
                ("POST /mcp HTTP/1.1\r\nHost: evil.example.org:$port\r\nAuthorization: Bearer $token\r\nContent-Type: application/json\r\n" +
                    "Accept: application/json, text/event-stream\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").encodeToByteArray(),
            )
            assertContains(socket.getInputStream().bufferedReader().readLine(), "403")
        }
    }

    /** The protocol of 2026-07-28 has no handshake: every request says which version it speaks. */
    @Test
    fun `the protocol without a handshake works as well`() {
        val meta = """"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientInfo":{"name":"test","version":"1"},"io.modelcontextprotocol/clientCapabilities":{}}"""
        fun modern(method: String, params: String = "", name: String? = null, auth: String = "Bearer $token"): HttpResponse<String> {
            val request = HttpRequest.newBuilder(URI(server.url)).header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", "2026-07-28").header("Mcp-Method", method).header("Authorization", auth)
                .apply { if (name != null) header("Mcp-Name", name) }
                .POST(HttpRequest.BodyPublishers.ofString("""{"jsonrpc":"2.0","id":${nextId++},"method":"$method","params":{$params$meta}}""")).build()
            return http.send(request, HttpResponse.BodyHandlers.ofString())
        }
        assertContains(modern("server/discover").body(), "\"supportedVersions\":[\"2026-07-28\"]")
        assertContains(modern("tools/list").body(), "add_relationship")
        val add = """"name":"add_table","arguments":{"name":"customer","columns":[{"name":"id","type":"bigint"}]},"""
        assertEquals(401, modern("tools/call", add, "add_table", auth = "Bearer wrong").statusCode())
        assertEquals(Diagram(), host.diagram)
        val answer = modern("tools/call", add, "add_table")
        assertEquals(200, answer.statusCode(), answer.body())
        assertEquals(listOf("customer"), host.diagram.tables.map { it.name })
    }

    /** Ktor before 3.6.2 threw the error a second time in a coroutine of its own, where nobody could catch it (#252). */
    @Test
    fun `a port in use is reported to the caller only`() {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            assertFailsWith<BindException> { McpServer(host, port, token).start() }
            Thread.sleep(300)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        assertEquals(emptyList<Throwable>(), uncaught)
    }

    @Test
    fun `the server introduces itself and lists its tools`() {
        val info = initialize()["result"]!!.jsonObject
        assertEquals("ermaster2", info["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertContains(info["instructions"]!!.jsonPrimitive.content, "get_model")
        val tools = rpc("tools/list")["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(McpTools.tools.map { it.name }, tools)
        assertTrue("add_relationship" in tools && "generate_ddl" in tools)
    }

    @Test
    fun `exports of a model without a file need a path, and the diagram comes back as an image`() {
        initialize()
        call("add_table", """{"name":"customer","columns":[{"name":"id","type":"bigint","primary_key":true}]}""")
        assertEquals("The model has no file yet; give path for the file." to true, call("export_ddl"))
        assertEquals("The model has no file yet; give path for the file." to true, call("export_image"))
        val content = rpc("tools/call", """{"name":"show_diagram","arguments":{"scale":0.5}}""")["result"]!!.jsonObject["content"]!!.jsonArray
        assertEquals("The diagram at scale 0.50.", content[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("image/png", content[1].jsonObject["mimeType"]!!.jsonPrimitive.content)
    }

    @Test
    fun `tools change and read the model by name`() {
        initialize()
        val (created, error) = call(
            "add_table",
            """{"name":"customer","columns":[{"name":"id","type":"bigint","primary_key":true,"identity":"by_default"},{"name":"email","type":"text","not_null":true}]}""",
        )
        assertEquals(false, error, created)
        assertEquals("Created table customer with 2 column(s).", created)
        call("add_table", """{"name":"orders","columns":[{"name":"id","type":"bigint","primary_key":true}]}""")
        call("add_relationship", """{"parent":"customer","child":"orders","on_delete":"CASCADE"}""")
        assertEquals(listOf("id", "customer_id"), host.diagram.tables.single { it.name == "orders" }.columns.map { it.name })
        val (model, _) = call("get_model")
        assertContains(model, "Model: test.erm2")
        assertContains(model, "- orders -> customer (customer_id -> id) ON DELETE CASCADE")
        assertContains(call("generate_ddl").first, "REFERENCES customer")
    }

    @Test
    fun `refused changes come back as tool errors and change nothing`() {
        initialize()
        val (message, error) = call("add_columns", """{"table":"nope","columns":[{"name":"x","type":"int"}]}""")
        assertTrue(error)
        assertEquals("There is no table or view named \"nope\". Existing: none.", message)
        val (missing, missingError) = call("add_table", """{"columns":[]}""")
        assertTrue(missingError)
        assertEquals("Missing argument \"name\".", missing)
        // a tool that does not exist is an error of the protocol
        assertEquals("-32602", rpc("tools/call", """{"name":"nope","arguments":{}}""")["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        assertEquals(Diagram(), host.diagram)
    }

    @Test
    fun `DDL import, views and layout through the tools`() {
        initialize()
        call("add_table", """{"name":"customer","columns":[{"name":"id","type":"bigint","primary_key":true}]}""")
        val sql = "CREATE TABLE orders (id bigint PRIMARY KEY, customer_id bigint NOT NULL REFERENCES customer (id));\\nCREATE TRIGGER t AFTER INSERT ON orders EXECUTE FUNCTION f();"
        val (imported, error) = call("import_ddl", """{"sql":"$sql"}""")
        assertEquals(false, error, imported)
        assertContains(imported, "Added orders and 1 relationship(s).")
        assertContains(imported, "Own SQL: t (orders).")
        assertContains(imported, "Warnings:\n- 1 trigger(s) taken over as own SQL: t (orders)")
        assertEquals("CREATE TRIGGER t AFTER INSERT ON orders EXECUTE FUNCTION f();", host.diagram.sqlBlocks.single().sql)
        assertContains(call("get_model").first, "- orders -> customer (customer_id -> id)")
        assertEquals(false, call("add_view", """{"name":"big_customers","query":"SELECT id FROM customer"}""").second)

        val (layout, _) = call("get_layout")
        assertContains(layout, "- customer: x=")
        assertContains(layout, "Whole diagram: ")
        call("move_elements", """{"positions":[{"element":"orders","x":700,"y":20.4}]}""")
        val orders = host.diagram.tables.single { it.name == "orders" }.bounds
        assertEquals(700 to 20, orders.x to orders.y)
        assertContains(call("auto_arrange").first, "Arranged 3 table(s) and view(s).")
        assertTrue(host.diagram.tables.single { it.name == "orders" }.bounds.x != 700, "arranged anew")
        val (refused, refusedError) = call("move_elements", """{"positions":[{"element":"orders","x":"left","y":0}]}""")
        assertTrue(refusedError)
        assertEquals("Missing argument \"x\" (number).", refused)
    }
}
