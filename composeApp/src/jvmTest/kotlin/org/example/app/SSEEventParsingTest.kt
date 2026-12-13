package org.example.app

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests the JSON/SSE parsing edge cases of [QwenClient] through its public API
 * (`createSession` + `streamChat`) against a fake SSE server.
 *
 * Covers: unicode escapes, escaped quotes in content text, nested rawInput
 * objects, missing fields, and promptId filtering of turn_complete.
 */
class SSEEventParsingTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private var ssePayload: String = ""

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/session") { exchange ->
            val path = exchange.requestURI.path
            when {
                path == "/session" && exchange.requestMethod == "POST" ->
                    respond(exchange, 200, """{"sessionId":"fake-session-1"}""")
                path.endsWith("/prompt") && exchange.requestMethod == "POST" ->
                    respond(exchange, 202, """{"promptId":"prompt-1","lastEventId":0}""")
                path.endsWith("/events") -> respond(exchange, 200, ssePayload)
                else -> respond(exchange, 404, "{}")
            }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun respond(exchange: com.sun.net.httpserver.HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun newClient(): QwenClient {
        val client = QwenClient(baseUrl)
        client.createSession()
        return client
    }

    @Test
    fun `content text with unicode escape is decoded`() {
        val client = newClient()
        // Regular string: \\u0041 produces a literal backslash-u sequence in the JSON source.
        ssePayload = sseEvent(
            "\"sessionUpdate\":\"agent_message_chunk\",\"content\":{\"text\":\"hola \\u0041\"}",
        ) + "\n\n" + turnComplete()

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertEquals(1, chunks.size)
        assertEquals("hola A", chunks[0].content)
    }

    @Test
    fun `content text with escaped quotes is unescaped`() {
        val client = newClient()
        // Regular string: the JSON source contains \" (backslash-quote).
        ssePayload = sseEvent(
            "\"sessionUpdate\":\"agent_message_chunk\",\"content\":{\"text\":\"say \\\"hi\\\"\"}",
        ) + "\n\n" + turnComplete()

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertEquals(1, chunks.size)
        assertEquals("say \"hi\"", chunks[0].content)
    }

    @Test
    fun `rawInput with nested braces is extracted fully`() {
        val client = newClient()
        ssePayload = sseEvent(
            """"sessionUpdate":"tool_call","title":"exec","rawInput":{"cmd":{"args":["a","b"]}}""",
        ) + "\n\n" + turnComplete()

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertEquals(1, chunks.size)
        assertEquals("exec", chunks[0].toolCallName)
        assertEquals("""{"cmd":{"args":["a","b"]}}""", chunks[0].content)
    }

    @Test
    fun `tool_call without title produces no chunk`() {
        val client = newClient()
        ssePayload = sseEvent(
            """"sessionUpdate":"tool_call","rawInput":{"a":1}""",
        ) + "\n\n" + turnComplete()

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertTrue(chunks.isEmpty())
    }

    @Test
    fun `message chunk without content produces no chunk`() {
        val client = newClient()
        ssePayload = sseEvent(
            """"sessionUpdate":"agent_message_chunk"""",
        ) + "\n\n" + turnComplete()

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertTrue(chunks.isEmpty())
    }

    @Test
    fun `turn_complete from another prompt does not stop the stream`() {
        val client = newClient()
        ssePayload = sseEvent(
            """"sessionUpdate":"agent_message_chunk","content":{"text":"first"}""",
        ) + "\n\n" + turnComplete(promptId = "prompt-2") + "\n\n" + sseEvent(
            """"sessionUpdate":"agent_message_chunk","content":{"text":"second"}""",
        ) + "\n\n" + turnComplete()

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertEquals(2, chunks.size)
        assertEquals("first", chunks[0].content)
        assertEquals("second", chunks[1].content)
    }

    // --- helpers ---

    private fun sseEvent(updateFragment: String): String =
        """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"prompt-1","data":{"update":{$updateFragment}}}"""

    private fun turnComplete(promptId: String = "prompt-1") =
        """id: 99
event: turn_complete
data: {"id":99,"type":"turn_complete","promptId":"$promptId"}"""
}