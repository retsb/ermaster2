package org.ermaster2.app

import org.ermaster2.model.Diagram
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpServiceTest {
    private var editor = EditorState(Diagram())
    private val service by lazy { McpService { editor } }
    private val port = ServerSocket(0).use { it.localPort }
    private val http = HttpClient.newHttpClient()

    @BeforeTest
    fun clear() = MemoryPreferences.clear()

    @AfterTest
    fun stop() {
        service.stop()
        MemoryPreferences.clear()
    }

    private fun addTable(name: String, token: String?): HttpResponse<String> {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"add_table","arguments":""" +
            """{"name":"$name","columns":[{"name":"id","type":"bigint","primary_key":true}]}}}"""
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/mcp"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header("Authorization", "Bearer $token")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun `switched off, nothing starts`() {
        service.startIfEnabled()
        assertNull(service.runningUrl)
        assertNull(service.error)
        assertNull(service.settings.token)
    }

    @Test
    fun `switching on creates a token, stores the settings and starts the server, switching off stops it`() {
        service.update(McpSettings(enabled = true, port = port))
        assertEquals("http://127.0.0.1:$port/mcp", service.runningUrl)
        val token = assertNotNull(service.settings.token)
        assertEquals(McpSettings(enabled = true, port = port, token = token), AppSettings.loadMcp())

        service.update(service.settings.copy(enabled = false))
        assertNull(service.runningUrl)
        assertEquals(token, AppSettings.loadMcp().token, "clients stay set up")
        ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close()
    }

    @Test
    fun `an AI changes the model that is open at the time of the call`() {
        service.update(McpSettings(enabled = true, port = port))
        val token = service.settings.token
        assertEquals(200, addTable("first", token).statusCode())
        val before = editor
        assertEquals(listOf("first"), before.diagram.tables.map { it.name })
        assertTrue(before.history.canUndo)

        editor = EditorState(Diagram())
        assertContains(addTable("second", token).body(), "second")
        assertEquals(listOf("second"), editor.diagram.tables.map { it.name })
        assertEquals(listOf("first"), before.diagram.tables.map { it.name })
    }

    @Test
    fun `a new token locks out clients with the old one`() {
        service.update(McpSettings(enabled = true, port = port))
        val old = service.settings.token
        service.renewToken()
        assertNotEquals(old, service.settings.token)
        assertEquals(401, addTable("nope", old).statusCode())
        assertEquals(200, addTable("yes", service.settings.token).statusCode())
        assertEquals(listOf("yes"), editor.diagram.tables.map { it.name })
    }

    @Test
    fun `a taken port is reported, and the server starts once it is free`() {
        ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).use {
            service.update(McpSettings(enabled = true, port = port))
            assertNull(service.runningUrl)
            assertFalse(service.error.isNullOrBlank())
        }
        service.startIfEnabled()
        assertNotNull(service.runningUrl)
        assertNull(service.error)
    }
}
