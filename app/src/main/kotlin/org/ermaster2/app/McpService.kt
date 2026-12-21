package org.ermaster2.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ermaster2.aiops.OpResult
import org.ermaster2.mcp.ModelHost
import org.ermaster2.model.Diagram

/** Stored settings of the MCP server; [token] is created when the server is first switched on. */
data class McpSettings(val enabled: Boolean = false, val port: Int = McpServer.DEFAULT_PORT, val token: String? = null)

/**
 * Runs the MCP server while it is switched on and connects it to the editor that is open at the time of each call.
 * All model access happens on the UI thread.
 */
class McpService(private val editor: () -> EditorState) {
    var settings by mutableStateOf(AppSettings.loadMcp())
        private set

    /** Address while the server runs. */
    var runningUrl by mutableStateOf<String?>(null)
        private set

    /** Why the server could not start (e.g. port taken). */
    var error by mutableStateOf<String?>(null)
        private set
    private var server: McpServer? = null

    private val host = object : ModelHost {
        override suspend fun name(): String = withContext(Dispatchers.Main) { editor().name }
        override suspend fun <T> read(block: (Diagram) -> T): T = withContext(Dispatchers.Main) { block(editor().diagram) }
        override suspend fun file(): java.nio.file.Path? = withContext(Dispatchers.Main) { editor().path }
        override suspend fun change(block: (Diagram) -> OpResult): String = withContext(Dispatchers.Main) {
            editor().applyAiChange { block(it).let { r -> r.diagram to r.message } }
        }
    }

    /** Starts the server if it is switched on (at program start). */
    fun startIfEnabled() {
        if (settings.enabled) restart()
    }

    /** Applies changed settings: stores them and starts, restarts or stops the server. */
    fun update(next: McpSettings) {
        val withToken = if (next.enabled && next.token == null) next.copy(token = McpServer.newToken()) else next
        settings = withToken
        AppSettings.saveMcp(withToken)
        if (withToken.enabled) restart() else stop()
    }

    /** New token; clients must be set up again. */
    fun renewToken() = update(settings.copy(token = McpServer.newToken()))

    private fun restart() {
        stop()
        val token = settings.token ?: McpServer.newToken().also { settings = settings.copy(token = it); AppSettings.saveMcp(settings) }
        val next = McpServer(host, settings.port, token)
        try {
            next.start()
            server = next
            runningUrl = next.url
            error = null
        } catch (e: Exception) {
            runCatching { next.stop() }
            error = e.message ?: e.javaClass.simpleName
        }
    }

    fun stop() {
        server?.stop()
        server = null
        runningUrl = null
    }
}
