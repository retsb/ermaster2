package org.ermaster2.app

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import org.ermaster2.mcp.McpTools
import org.ermaster2.mcp.ModelHost
import org.ermaster2.mcp.STDIO_OPTION
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * MCP server for AI clients (e.g. Claude Code): Streamable HTTP, stateless, on 127.0.0.1 only, every request needs
 * `Authorization: Bearer <token>`. The tools ([McpTools]) read and change the model open in the app.
 */
class McpServer(private val host: ModelHost, val port: Int, private val token: String) {
    private var engine: EmbeddedServer<*, *>? = null

    val url: String get() = "http://127.0.0.1:$port/mcp"

    /** Starts listening; throws if the port is taken. */
    fun start() {
        // Ktor also throws a taken port in a coroutine of its own, where nobody can catch it: find out before
        ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close()
        val expected = "Bearer $token".encodeToByteArray()
        val server = embeddedServer(CIO, port = port, host = "127.0.0.1") {
            install(createApplicationPlugin("ERMaster2-Token") {
                onCall { call ->
                    val given = call.request.headers[HttpHeaders.Authorization]?.encodeToByteArray() ?: ByteArray(0)
                    if (!MessageDigest.isEqual(given, expected)) {
                        call.respondText("Missing or wrong token (Authorization: Bearer …)", status = HttpStatusCode.Unauthorized)
                    }
                }
            })
            mcpStatelessStreamableHttp { McpTools.server(host, AppInfo.version) }
        }
        server.start(wait = false)
        engine = server
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 200, timeoutMillis = 1000)
        engine = null
    }

    companion object {
        const val DEFAULT_PORT = 7413

        /** Random token, 32 bytes as hex. */
        fun newToken(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /**
         * Command that registers the stdio server (the installed program started with `--mcp-stdio`) in Claude Code;
         * [launcher] is the program's path, quoted when it contains blanks.
         */
        fun claudeCodeStdioCommand(launcher: String): String {
            val program = if (launcher.any { it.isWhitespace() }) "\"$launcher\"" else launcher
            return "claude mcp add ermaster2-files -- $program $STDIO_OPTION"
        }

        /** Path of the installed program's launcher; `null` when not started through it (e.g. from Gradle). */
        fun installedLauncher(): String? = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }

        /** Command that registers the server in Claude Code. */
        fun claudeCodeCommand(port: Int, token: String) =
            "claude mcp add --transport http ermaster2 http://127.0.0.1:$port/mcp --header \"Authorization: Bearer $token\""
    }
}
