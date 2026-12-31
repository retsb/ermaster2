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

    private fun launch(vararg args: String) {
        server = thread(isDaemon = true) { StdioServer.run(args.toList(), serverIn, serverOut) }
    }

    private fun start(vararg args: String) {
        launch(*args)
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
        val text = result["content"]!!.jsonArray.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString("\n")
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

    /** The protocol of 2026-07-28 has no handshake: every request says which version it speaks. */
    @Test
    fun `the protocol without a handshake works as well`() {
        launch()
        val meta = """"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientInfo":{"name":"test","version":"1"},"io.modelcontextprotocol/clientCapabilities":{}}"""
        val file = dir.resolve("shop.erm2")
        rpc("tools/call", """{"name":"new_model","arguments":{"path":"${json(file)}","database":"sqlite"},$meta}""")
        val added = rpc("tools/call", """{"name":"add_table","arguments":{"name":"customer","columns":[{"name":"id","type":"integer"}]},$meta}""")
        assertTrue("result" in added, added.toString())
        assertEquals(listOf("customer"), NativeFormat.read(file).tables.map { it.name })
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

    private fun shop(database: String = "postgresql"): Path {
        val file = dir.resolve("shop.erm2")
        start()
        call("new_model", """{"path":"${json(file)}","database":"$database"}""")
        call("add_table", """{"name":"customer","columns":[{"name":"id","type":"bigint","primary_key":true},{"name":"email","type":"text","comment":"login"}]}""")
        call("add_table", """{"name":"orders","columns":[{"name":"id","type":"bigint","primary_key":true}]}""")
        assertEquals(false, call("add_relationship", """{"parent":"customer","child":"orders"}""").second)
        return file
    }

    @Test
    fun `the DDL comes with the options of the SQL export and is written to a file`() {
        val file = shop()
        val (plain, _) = call("generate_ddl")
        assertTrue("DROP TABLE" !in plain, plain)
        assertContains(plain, "COMMENT ON COLUMN")
        val (options, optionsError) = call("generate_ddl", """{"drop_tables":true,"comments":false,"foreign_keys":false}""")
        assertEquals(false, optionsError, options)
        assertContains(options, "DROP TABLE IF EXISTS")
        assertTrue("COMMENT ON" !in options && "REFERENCES" !in options, options)

        val (written, error) = call("export_ddl", """{"drop_tables":true}""")
        assertEquals(false, error, written)
        val sql = dir.resolve("shop.sql")
        assertEquals("Wrote the DDL (${Files.readString(sql).lines().size} lines) to $sql.", written)
        assertContains(Files.readString(sql), "DROP TABLE IF EXISTS")
        assertContains(Files.readString(sql), "REFERENCES")
        // an existing file only with overwrite, relative paths next to the model, and only .sql/.ddl
        assertEquals("$sql exists already; pass overwrite: true or another path." to true, call("export_ddl"))
        assertEquals(false, call("export_ddl", """{"overwrite":true}""").second)
        assertEquals(false, call("export_ddl", """{"path":"sql/schema.ddl"}""").second)
        assertTrue(Files.isRegularFile(dir.resolve("sql/schema.ddl")))
        assertEquals("The file must end in .sql or .ddl: $file" to true, call("export_ddl", """{"path":"shop.erm2","overwrite":true}"""))
        assertTrue(NativeFormat.read(file).tables.size == 2, "the model is untouched")
    }

    @Test
    fun `an option the database does not offer is refused with the ones it offers`() {
        shop("sqlite")
        val (message, error) = call("generate_ddl", """{"create_schemas":true}""")
        assertTrue(error)
        assertEquals("SQLite offers no \"create_schemas\"; its options: drop_tables, foreign_keys, indexes, comments, own_sql.", message)
    }

    @Test
    fun `the diagram comes back as an image and is written as PNG or SVG`() {
        shop()
        val result = rpc("tools/call", """{"name":"show_diagram","arguments":{}}""")["result"]!!.jsonObject
        val content = result["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals("The diagram at scale 1.00.", content[0]["text"]!!.jsonPrimitive.content)
        assertEquals("image/png", content[1]["mimeType"]!!.jsonPrimitive.content)
        val png = java.util.Base64.getDecoder().decode(content[1]["data"]!!.jsonPrimitive.content)
        val image = javax.imageio.ImageIO.read(png.inputStream())
        assertTrue(image.width in 100..2000, "${image.width}")
        assertTrue(call("show_diagram", """{"scale":5}""").second)

        val (written, error) = call("export_image")
        assertEquals(false, error, written)
        val pngFile = dir.resolve("shop.png")
        assertEquals("Wrote the diagram as PNG at scale 2.0 (${Files.size(pngFile)} bytes) to $pngFile.", written)
        // the image is ceil(width * scale) pixels wide, so for a fractional diagram width twice scale 1 can be one more
        val width = javax.imageio.ImageIO.read(pngFile.toFile()).width
        assertTrue(width in image.width * 2 - 1..image.width * 2, "twice the size of scale 1: $width for ${image.width}")
        val (svg, svgError) = call("export_image", """{"path":"img/shop.svg"}""")
        assertEquals(false, svgError, svg)
        assertContains(Files.readString(dir.resolve("img/shop.svg")), "<svg")
        assertContains(call("export_image", """{"path":"shop.jpg"}""").first, "The file must end in .png or .svg")
    }

    @Test
    fun `only erm2 files are opened`() {
        start()
        val (erm, ermError) = call("open_model", """{"path":"${json(dir.resolve("old.erm"))}"}""")
        assertTrue(ermError)
        assertContains(erm, "Only .erm2 files can be used here")
        val (missing, missingError) = call("open_model", """{"path":"${json(dir.resolve("nope.erm2"))}"}""")
        assertTrue(missingError)
        assertContains(missing, "There is no file")
        Files.writeString(dir.resolve("broken.erm2"), "{")
        assertTrue(call("open_model", """{"path":"${json(dir.resolve("broken.erm2"))}"}""").second)
    }

    @Test
    fun `the server ends when its input has ended before the start`() {
        val run = thread(isDaemon = true) { StdioServer.run(emptyList(), java.io.InputStream.nullInputStream(), java.io.ByteArrayOutputStream()) }
        run.join(5000)
        assertTrue(!run.isAlive, "still waiting for the client")
    }
}
