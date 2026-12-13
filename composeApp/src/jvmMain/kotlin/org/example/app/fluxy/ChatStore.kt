package org.example.app.fluxy

import com.hoopcarpool.fluxy.FluxyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fluxy store that owns the chat state and registers its reducers.
 *
 * The [Dispatcher] calls [init] once when the store list is configured, so reducers
 * are registered automatically.
 *
 * When a [SendMessageAction] is received, the store invokes the [ChatController] to
 * handle the HTTP request. The controller will dispatch [AppendChunkAction] and
 * [ResponseCompletedAction] as the response streams in.
 */
class ChatStore(
    private val controller: ChatController
) : FluxyStore<ChatState>(ChatState()) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun init() {
        reduce<SendMessageAction> {
            val newMessages = state.messages +
                ChatMessage("user", it.text) +
                ChatMessage("assistant", "")
            
            // Invoke controller with the new messages
            scope.launch {
                controller.send(newMessages)
            }
            
            state.copy(messages = newMessages, isStreaming = true, error = null).asNewState()
        }

        reduce<AppendChunkAction> {
            val lastMessage = state.messages.lastOrNull()
            if (lastMessage != null && lastMessage.role == "assistant") {
                val updatedMessages = state.messages.dropLast(1) +
                    lastMessage.copy(content = lastMessage.content + it.chunk)
                state.copy(messages = updatedMessages).asNewState()
            } else {
                state.asNewState()
            }
        }

        reduce<ResponseCompletedAction> {
            state.copy(isStreaming = false).asNewState()
        }

        reduce<ErrorAction> {
            state.copy(isStreaming = false, error = it.message).asNewState()
        }

        reduce<ClearErrorAction> {
            state.copy(error = null).asNewState()
        }
    }
}