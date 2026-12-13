package org.example.app.fluxy

/** Distinguishes regular content from reasoning ("thinking") and tool calls. */
enum class MessageType { CONTENT, REASONING, TOOL_CALL }

/** A single chat message. */
data class ChatMessage(
    val role: String,
    val content: String,
    val type: MessageType = MessageType.CONTENT,
)

/** Immutable state held by the chat store. */
data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val error: String? = null,
    val contextTotal: Int? = null,
    val contextUsed: Int? = null,
)