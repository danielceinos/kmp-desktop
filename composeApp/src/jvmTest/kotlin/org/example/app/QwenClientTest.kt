package org.example.app

import com.sun.net.httpserver.HttpServer
import org.example.app.fluxy.MessageType
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Tests [QwenClient] against a fake daemon implemented with [HttpServer].
 *
 * The fake server records request bodies and headers so tests can verify
 * what the client sends (escaped prompt, Last-Event-ID) and serves canned SSE
 * streams to verify event mapping.
 */
class QwenClientTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    private var sessionRequestBody: String? = null
    private var promptRequestBody: String? = null
    private var lastEventIdHeader: String? = null
    private var ssePayload: String = ""

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/session") { exchange ->
            val path = exchange.requestURI.path
            when {
                path == "/session" && exchange.requestMethod == "POST" -> {
                    sessionRequestBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                    respond(exchange, 200, """{"sessionId":"fake-session-1"}""")
                }
                path.endsWith("/prompt") && exchange.requestMethod == "POST" -> {
                    promptRequestBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                    respond(exchange, 202, """{"promptId":"prompt-1","lastEventId":42}""")
                }
                path.endsWith("/events") -> {
                    lastEventIdHeader = exchange.requestHeaders.getFirst("Last-Event-ID")
                    respond(exchange, 200, ssePayload)
                }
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

    private fun newClientWithSession(): QwenClient {
        val client = QwenClient(baseUrl)
        client.createSession()
        return client
    }

    @Test
    fun `createSession posts thread scope and returns session id`() {
        val client = QwenClient(baseUrl)

        val sessionId = client.createSession()

        assertEquals("fake-session-1", sessionId)
        assertTrue(sessionRequestBody!!.contains("\"sessionScope\":\"thread\""))
    }

    @Test
    fun `streamChat without session throws`() {
        val client = QwenClient(baseUrl)

        assertFailsWith<RuntimeException> {
            client.streamChat("hola") {}
        }
    }

    @Test
    fun `streamChat sends escaped prompt body`() {
        val client = newClientWithSession()
        ssePayload = ""

        client.streamChat("di \"hola\"\nmañana") {}

        val body = promptRequestBody!!
        assertTrue(body.contains("di \\\"hola\\\""), "quotes must be escaped: $body")
        assertTrue(body.contains("\\n"), "newlines must be escaped: $body")
        assertTrue(!body.contains("\"di \"hola\""), "raw quotes must not appear")
    }

    @Test
    fun `streamChat sends Last-Event-ID from prompt response`() {
        val client = newClientWithSession()
        ssePayload = ""

        client.streamChat("hola") {}

        assertEquals("42", lastEventIdHeader)
    }

    @Test
    fun `streamChat maps thought, message and tool_call events`() {
        val client = newClientWithSession()
        ssePayload = buildSse(
            thoughtChunk("thinking hard"),
            messageChunk("Hello!"),
            toolCall("read_file", """{"path":"x.txt"}"""),
            turnComplete(),
        )

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertEquals(3, chunks.size)
        assertEquals(MessageType.REASONING, chunks[0].type)
        assertEquals("thinking hard", chunks[0].content)
        assertEquals(MessageType.CONTENT, chunks[1].type)
        assertEquals("Hello!", chunks[1].content)
        assertEquals(MessageType.TOOL_CALL, chunks[2].type)
        assertEquals("read_file", chunks[2].toolCallName)
        assertEquals("""{"path":"x.txt"}""", chunks[2].content)
    }

    @Test
    fun `streamChat ignores events from other prompts`() {
        val client = newClientWithSession()
        ssePayload = buildSse(
            messageChunk("other prompt", promptId = "prompt-2"),
            turnComplete(promptId = "prompt-2"),
        )

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertTrue(chunks.isEmpty())
    }

    @Test
    fun `streamChat ignores user_message_chunk and usage_update`() {
        val client = newClientWithSession()
        ssePayload = buildSse(
            """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"prompt-1","data":{"update":{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"echo"}}}}""",
            """id: 2
event: session_update
data: {"id":2,"type":"session_update","promptId":"prompt-1","data":{"update":{"sessionUpdate":"usage_update","used":100}}}""",
            turnComplete(),
        )

        val chunks = mutableListOf<StreamChunk>()
        client.streamChat("hola") { chunks.add(it) }

        assertTrue(chunks.isEmpty())
    }

    @Test
    fun `streamChat throws on turn_error`() {
        val client = newClientWithSession()
        ssePayload = buildSse(
            """id: 1
event: turn_error
data: {"id":1,"type":"turn_error","promptId":"prompt-1","message":"modelo caído"}""",
        )

        val error = assertFailsWith<RuntimeException> {
            client.streamChat("hola") {}
        }
        assertEquals("modelo caído", error.message)
    }

    // --- SSE payload builders ---

    private fun messageChunk(text: String, promptId: String = "prompt-1") =
        """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"$promptId","data":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"$text","type":"text"}}}}"""

    private fun thoughtChunk(text: String, promptId: String = "prompt-1") =
        """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"$promptId","data":{"update":{"sessionUpdate":"agent_thought_chunk","content":{"text":"$text","type":"text"}}}}"""

    private fun toolCall(title: String, rawInput: String, promptId: String = "prompt-1") =
        """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"$promptId","data":{"update":{"sessionUpdate":"tool_call","title":"$title","rawInput":$rawInput}}}"""

    private fun turnComplete(promptId: String = "prompt-1") =
        """id: 99
event: turn_complete
data: {"id":99,"type":"turn_complete","promptId":"$promptId"}"""

    private fun buildSse(vararg events: String): String =
        events.joinToString("\n\n") + "\n\n"
}