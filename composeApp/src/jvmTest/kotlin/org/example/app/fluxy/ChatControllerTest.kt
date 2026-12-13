package org.example.app.fluxy

import com.hoopcarpool.fluxy.Dispatcher
import com.hoopcarpool.fluxy.NoOpLogger
import com.sun.net.httpserver.HttpServer
import org.example.app.QwenDaemon
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End-to-end tests for [ChatController] against fake daemon and llama.cpp
 * servers. Uses a real [ChatStore] + [Dispatcher] to observe the resulting state.
 *
 * [ChatController.send] runs asynchronously on Dispatchers.IO, so assertions
 * poll the store state with a timeout.
 */
class ChatControllerTest {

    private lateinit var daemonServer: HttpServer
    private lateinit var llamaServer: HttpServer

    private var promptRequestBody: String? = null
    private var ssePayload: String = ""
    private var llamaStatus: Int = 200
    private var llamaBody: String =
        """{"ok":true,"context_length":81920,"last_request":{"prompt_tokens":53377}}"""

    @Before
    fun setUp() {
        daemonServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        daemonServer.createContext("/health") { exchange ->
            respond(exchange, 200, """{"status":"ok"}""")
        }
        daemonServer.createContext("/session") { exchange ->
            val path = exchange.requestURI.path
            when {
                path == "/session" && exchange.requestMethod == "POST" ->
                    respond(exchange, 200, """{"sessionId":"fake-session-1"}""")
                path.endsWith("/prompt") && exchange.requestMethod == "POST" -> {
                    promptRequestBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                    respond(exchange, 202, """{"promptId":"prompt-1","lastEventId":0}""")
                }
                path.endsWith("/events") -> respond(exchange, 200, ssePayload)
                else -> respond(exchange, 404, "{}")
            }
        }
        daemonServer.start()

        llamaServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        llamaServer.createContext("/health") { exchange ->
            if (llamaStatus == 200) {
                val bytes = llamaBody.toByteArray(Charsets.UTF_8)
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } else {
                exchange.sendResponseHeaders(llamaStatus, -1)
            }
        }
        llamaServer.start()
    }

    @After
    fun tearDown() {
        daemonServer.stop(0)
        llamaServer.stop(0)
    }

    private fun respond(exchange: com.sun.net.httpserver.HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    /** Wires a real store + dispatcher + controller against the fake servers. */
    private fun newSetup(): Triple<Dispatcher, ChatController, ChatStore> {
        val dispatcher = Dispatcher(logger = NoOpLogger())
        val daemon = QwenDaemon(port = daemonServer.address.port)
        val controller = ChatController(
            dispatcher = dispatcher,
            daemon = daemon,
            llamaBaseUrl = "http://127.0.0.1:${llamaServer.address.port}",
        )
        val store = ChatStore(controller)
        dispatcher.stores = listOf(store)
        return Triple(dispatcher, controller, store)
    }

    private fun waitFor(timeoutMs: Long = 5_000, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            Thread.sleep(50)
        }
        return predicate()
    }

    @Test
    fun `happy path streams content, completes turn and updates context`() {
        val (dispatcher, _, store) = newSetup()
        ssePayload = """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"prompt-1","data":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"Hola! ¿En qué puedo ayudarte?","type":"text"}}}}

id: 2
event: turn_complete
data: {"id":2,"type":"turn_complete","promptId":"prompt-1"}"""

        dispatcher.dispatch(SendMessageAction("hola"))

        // ContextUpdateAction is dispatched after ResponseCompletedAction, so wait for both.
        val done = waitFor { !store.state.isStreaming && store.state.contextTotal != null }
        assertTrue(done, "turn should complete and context should update")

        val contentMessages = store.state.messages.filter { it.type == MessageType.CONTENT }
        assertTrue(contentMessages.any { it.content.contains("Hola!") })
        assertFalse(store.state.isStreaming)
        assertNull(store.state.error)
        assertEquals(81920, store.state.contextTotal)
        assertEquals(53377, store.state.contextUsed)

        // The daemon received the user text.
        assertTrue(promptRequestBody!!.contains("hola"))
    }

    @Test
    fun `send with no user message does not call the daemon`() {
        val (_, controller, store) = newSetup()

        controller.send(emptyList())
        Thread.sleep(300)

        assertNull(promptRequestBody)
        assertTrue(store.state.messages.isEmpty())
    }

    @Test
    fun `turn_error dispatches ErrorAction`() {
        val (dispatcher, _, store) = newSetup()
        ssePayload = """id: 1
event: turn_error
data: {"id":1,"type":"turn_error","promptId":"prompt-1","message":"modelo caído"}"""

        dispatcher.dispatch(SendMessageAction("hola"))

        val done = waitFor { store.state.error != null }
        assertTrue(done, "error should be dispatched")
        assertEquals("modelo caído", store.state.error)
        assertFalse(store.state.isStreaming)
    }

    @Test
    fun `llama health failure leaves context untouched`() {
        llamaStatus = 404
        val (dispatcher, _, store) = newSetup()
        ssePayload = """id: 1
event: session_update
data: {"id":1,"type":"session_update","promptId":"prompt-1","data":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"ok","type":"text"}}}}

id: 2
event: turn_complete
data: {"id":2,"type":"turn_complete","promptId":"prompt-1"}"""

        dispatcher.dispatch(SendMessageAction("hola"))

        val done = waitFor { !store.state.isStreaming }
        assertTrue(done, "turn should complete")
        assertNull(store.state.contextTotal)
        assertNull(store.state.contextUsed)
    }
}