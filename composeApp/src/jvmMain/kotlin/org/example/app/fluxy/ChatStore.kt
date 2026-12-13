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
            // Create user message and an empty reasoning message for this turn.
            // The reasoning message will be populated as reasoning chunks arrive.
            val newMessages = state.messages +
                ChatMessage("user", it.text) +
                ChatMessage("assistant", "", MessageType.REASONING)
            
            // Invoke controller with the new messages
            scope.launch {
                controller.send(newMessages)
            }
            
            state.copy(messages = newMessages, isStreaming = true, error = null).asNewState()
        }

        reduce<AppendChunkAction> {
            val updated = when (it.type) {
                MessageType.REASONING -> {
                    // Check if the LAST message is a reasoning message.
                    // If yes, append to it (same reasoning block).
                    // If no (tool call or content in between), start a new reasoning block.
                    val lastMessage = state.messages.lastOrNull()
                    if (lastMessage != null && lastMessage.type == MessageType.REASONING) {
                        val list = state.messages.toMutableList()
                        val idx = state.messages.lastIndex
                        list[idx] = lastMessage.copy(content = lastMessage.content + it.chunk)
                        list
                    } else {
                        // New reasoning block after a tool call or content.
                        state.messages + ChatMessage("assistant", it.chunk, MessageType.REASONING)
                    }
                }
                MessageType.TOOL_CALL -> {
                    // Each tool call becomes its own message.
                    val label = it.toolCallName ?: "tool"
                    state.messages + ChatMessage(
                        "assistant",
                        "🔧 $label(${it.chunk})",
                        MessageType.TOOL_CALL,
                    )
                }
                MessageType.CONTENT -> {
                    val lastMessage = state.messages.lastOrNull()
                    if (lastMessage != null && lastMessage.role == "assistant" &&
                        lastMessage.type == MessageType.CONTENT
                    ) {
                        state.messages.dropLast(1) +
                            lastMessage.copy(content = lastMessage.content + it.chunk)
                    } else {
                        state.messages + ChatMessage("assistant", it.chunk, MessageType.CONTENT)
                    }
                }
            }
            state.copy(messages = updated).asNewState()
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

        reduce<ContextUpdateAction> {
            state.copy(contextTotal = it.totalTokens, contextUsed = it.usedTokens).asNewState()
        }
    }
}