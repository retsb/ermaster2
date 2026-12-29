package org.ermaster2.mcp

import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Path

/** Option of the app's launcher that starts the stdio server instead of the window. */
const val STDIO_OPTION = "--mcp-stdio"

/**
 * Standalone MCP server over stdin/stdout (the AI client starts the app's launcher with [STDIO_OPTION] as a
 * subprocess): the model tools work on `.erm2` files ([FileHost]), without the app's window.
 */
object StdioServer {
    private const val FILE_INSTRUCTIONS =
        " This server works on .erm2 files without the app: open_model or new_model picks the file (relative paths " +
            "start in the working directory), and every change is saved at once. If the file is open in the app, " +
            "the app shows the changes highlighted."

    /** Tools that pick the file, followed by the model tools. */
    fun tools(host: FileHost): List<McpTools.Tool> = listOf(
        McpTools.Tool(
            "open_model", "Opens an existing .erm2 file; the other tools then work on it, until another one is opened. Every change is saved to it at once. For a new file use new_model.",
            buildJsonObject { putJsonObject("path") { put("type", "string"); put("description", "Path of the .erm2 file") } },
            listOf("path"),
        ) { _, a -> host.open(Path.of(a.string("path"))) },
        McpTools.Tool(
            "new_model", "Creates an empty model in a new .erm2 file for a database and opens it. Refused if the file exists (open_model opens it). The database decides which types and features the model offers; convert_model makes a copy for another one.",
            buildJsonObject {
                putJsonObject("path") { put("type", "string"); put("description", "Path of the new .erm2 file") }
                putJsonObject("database") {
                    put("type", "string")
                    put("description", "Database of the model")
                    putJsonArray("enum") { Database.entries.forEach { add(JsonPrimitive(it.id)) } }
                }
            },
            listOf("path", "database"),
        ) { _, a ->
            val id = a.string("database").trim().lowercase()
            val database = Database.ofId(id)
                ?: throw IllegalArgumentException("Unknown database \"$id\"; use one of " + Database.entries.joinToString(", ") { it.id } + ".")
            host.create(Path.of(a.string("path")), Diagram(database = database)) + " Database: ${DialectConfig.of(database).name}."
        },
    ) + McpTools.tools

    /** Serves until the client closes the connection; `args`: an optional file to open at once. */
    fun run(args: List<String>, input: InputStream = System.`in`, output: OutputStream = System.out) = runBlocking {
        // stdout belongs to the protocol: anything a library prints goes to stderr instead
        val protocol = if (output === System.out) PrintStream(System.out, true).also { System.setOut(System.err) } else output
        Texts.language = Language.ENGLISH
        val host = FileHost(args.firstOrNull()?.let { Path.of(it) })
        val server = McpTools.server(host, version(), tools(host), McpTools.INSTRUCTIONS + FILE_INSTRUCTIONS)
        val closed = CompletableDeferred<Unit>()
        val transport = StdioServerTransport(input.asSource().buffered(), protocol.asSink().buffered())
        // before the session starts: input that has ended already closes it at once
        transport.onClose { closed.complete(Unit) }
        server.createSession(transport)
        closed.await()
    }

    /** Version of the program, for the protocol and `--version`. */
    fun version(): String = System.getProperty("ermaster2.version") ?: StdioServer::class.java.`package`?.implementationVersion ?: "dev"
}
