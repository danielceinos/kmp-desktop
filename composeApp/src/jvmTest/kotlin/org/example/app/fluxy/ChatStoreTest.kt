package org.example.app.fluxy

import com.hoopcarpool.fluxy.Dispatcher
import com.hoopcarpool.fluxy.NoOpLogger
import io.mockk.mockk
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests the reducers registered by [ChatStore] through a real [Dispatcher].
 *
 * [ChatStore.dispatch] is internal, so actions must go through the dispatcher.
 * Setting [Dispatcher.stores] runs the store's `init()` once, registering the reducers.
 */
class ChatStoreTest {

    private fun newStore(): Pair<ChatStore, Dispatcher> {
        val controller = mockk<ChatController>(relaxed = true)
        val store = ChatStore(controller)
        val dispatcher = Dispatcher(logger = NoOpLogger())
        dispatcher.stores = listOf(store)
        return store to dispatcher
    }

    @Test
    fun `SendMessageAction adds user message and empty reasoning message`() {
        val (store, dispatcher) = newStore()

        dispatcher.dispatch(SendMessageAction("hola"))

        val state = store.state
        assertEquals(2, state.messages.size)
        assertEquals("user", state.messages[0].role)
        assertEquals("hola", state.messages[0].content)
        assertEquals(MessageType.CONTENT, state.messages[0].type)
        assertEquals("assistant", state.messages[1].role)
        assertEquals("", state.messages[1].content)
        assertEquals(MessageType.REASONING, state.messages[1].type)
        assertTrue(state.isStreaming)
        assertNull(state.error)
    }

    @Test
    fun `CONTENT chunk creates new message when last is not content`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))

        dispatcher.dispatch(AppendChunkAction("Hello", MessageType.CONTENT))

        val last = store.state.messages.last()
        assertEquals(MessageType.CONTENT, last.type)
        assertEquals("Hello", last.content)
        assertEquals(3, store.state.messages.size)
    }

    @Test
    fun `CONTENT chunk appends to last content message`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))
        dispatcher.dispatch(AppendChunkAction("Hello", MessageType.CONTENT))

        dispatcher.dispatch(AppendChunkAction(" world", MessageType.CONTENT))

        val last = store.state.messages.last()
        assertEquals(MessageType.CONTENT, last.type)
        assertEquals("Hello world", last.content)
        assertEquals(3, store.state.messages.size)
    }

    @Test
    fun `REASONING chunk appends to trailing reasoning message`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))

        dispatcher.dispatch(AppendChunkAction("pensando ", MessageType.REASONING))
        dispatcher.dispatch(AppendChunkAction("más", MessageType.REASONING))

        val last = store.state.messages.last()
        assertEquals(MessageType.REASONING, last.type)
        assertEquals("pensando más", last.content)
        assertEquals(2, store.state.messages.size)
    }

    @Test
    fun `REASONING chunk after content starts a new reasoning block`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))
        dispatcher.dispatch(AppendChunkAction("pensando", MessageType.REASONING))
        dispatcher.dispatch(AppendChunkAction("respuesta", MessageType.CONTENT))

        dispatcher.dispatch(AppendChunkAction("nuevo pensamiento", MessageType.REASONING))

        val messages = store.state.messages
        assertEquals(4, messages.size)
        assertEquals(MessageType.REASONING, messages[3].type)
        assertEquals("nuevo pensamiento", messages[3].content)
    }

    @Test
    fun `TOOL_CALL chunk creates its own message with label`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))

        dispatcher.dispatch(AppendChunkAction("""{"path":"x.txt"}""", MessageType.TOOL_CALL, "read_file"))

        val last = store.state.messages.last()
        assertEquals(MessageType.TOOL_CALL, last.type)
        assertEquals("🔧 read_file({\"path\":\"x.txt\"})", last.content)
    }

    @Test
    fun `TOOL_CALL without name falls back to tool label`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))

        dispatcher.dispatch(AppendChunkAction("args", MessageType.TOOL_CALL, null))

        val last = store.state.messages.last()
        assertEquals("🔧 tool(args)", last.content)
    }

    @Test
    fun `ResponseCompletedAction stops streaming`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))
        assertTrue(store.state.isStreaming)

        dispatcher.dispatch(ResponseCompletedAction())

        assertFalse(store.state.isStreaming)
    }

    @Test
    fun `ErrorAction sets error and stops streaming`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(SendMessageAction("hola"))

        dispatcher.dispatch(ErrorAction("fallo de red"))

        assertEquals("fallo de red", store.state.error)
        assertFalse(store.state.isStreaming)
    }

    @Test
    fun `ClearErrorAction removes error`() {
        val (store, dispatcher) = newStore()
        dispatcher.dispatch(ErrorAction("fallo"))

        dispatcher.dispatch(ClearErrorAction())

        assertNull(store.state.error)
    }

    @Test
    fun `ContextUpdateAction stores context usage`() {
        val (store, dispatcher) = newStore()

        dispatcher.dispatch(ContextUpdateAction(81920, 53377))

        assertEquals(81920, store.state.contextTotal)
        assertEquals(53377, store.state.contextUsed)
    }

    @Test
    fun `each turn gets its own fresh reasoning message`() {
        val (store, dispatcher) = newStore()

        dispatcher.dispatch(SendMessageAction("turno 1"))
        dispatcher.dispatch(AppendChunkAction("pienso 1", MessageType.REASONING))
        dispatcher.dispatch(ResponseCompletedAction())

        dispatcher.dispatch(SendMessageAction("turno 2"))
        dispatcher.dispatch(AppendChunkAction("pienso 2", MessageType.REASONING))

        val state = store.state
        // Turn 1: user + reasoning("pienso 1"). Turn 2: user + fresh empty reasoning filled with "pienso 2".
        assertEquals(4, state.messages.size)
        assertEquals("pienso 1", state.messages[1].content)
        assertEquals("user", state.messages[2].role)
        assertEquals("pienso 2", state.messages[3].content)
        assertEquals(MessageType.REASONING, state.messages[3].type)
    }
}