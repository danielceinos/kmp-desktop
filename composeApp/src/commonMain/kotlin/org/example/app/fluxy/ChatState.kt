package org.example.app.fluxy

/** A single chat message. */
data class ChatMessage(val role: String, val content: String)

/** Immutable state held by the chat store. */
data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val error: String? = null,
)