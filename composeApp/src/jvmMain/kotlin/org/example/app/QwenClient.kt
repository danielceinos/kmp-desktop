package org.example.app

import org.example.app.fluxy.MessageType
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/** A parsed chunk from the streaming response. */
data class StreamChunk(
    val type: MessageType,
    val content: String,
    val toolCallName: String? = null,
)

/**
 * Client for the Qwen Code daemon.
 *
 * Manages a session and streams chat responses via Server-Sent Events (SSE).
 * The daemon maintains conversation history, so only the new user message
 * is sent per turn.
 */
class QwenClient(private val baseUrl: String) {
    private var sessionId: String? = null

    /** Creates a new thread-scoped session. Returns the session ID. */
    fun createSession(): String {
        val body = """{"sessionScope":"thread"}"""
        val conn = URL("$baseUrl/session").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        
        conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
        
        val status = conn.responseCode
        if (status != 200) {
            val errorBody = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            throw RuntimeException("Error creando sesión: $status - $errorBody")
        }
        
        val response = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        sessionId = extractString(response, "sessionId")
            ?: throw RuntimeException("No se pudo extraer sessionId")
        println("[QwenClient] Sesión creada: $sessionId")
        return sessionId!!
    }

    /**
     * Sends a prompt and streams the response via SSE.
     *
     * @param prompt The user's message text.
     * @param onChunk Called for each parsed chunk (content, reasoning, or tool call).
     */
    fun streamChat(prompt: String, onChunk: (StreamChunk) -> Unit) {
        val sid = sessionId ?: throw RuntimeException("No hay sesión activa")

        // 1. Send the prompt.
        val body = """{"prompt":[{"type":"text","text":"${escapeJson(prompt)}"}]}"""
        val promptConn = URL("$baseUrl/session/$sid/prompt").openConnection() as HttpURLConnection
        promptConn.requestMethod = "POST"
        promptConn.setRequestProperty("Content-Type", "application/json")
        promptConn.doOutput = true
        
        promptConn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
        
        val promptStatus = promptConn.responseCode
        if (promptStatus != 202) {
            throw RuntimeException("Error enviando prompt: $promptStatus")
        }
        
        val promptResponse = promptConn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }

        val promptId = extractString(promptResponse, "promptId")
            ?: throw RuntimeException("No se pudo extraer promptId")
        val lastEventId = extractLong(promptResponse, "lastEventId")?.toString() ?: "0"
        println("[QwenClient] Prompt enviado: $promptId")

        // 2. Subscribe to SSE and read events until turn completes.
        val sseConn = URL("$baseUrl/session/$sid/events").openConnection() as HttpURLConnection
        sseConn.requestMethod = "GET"
        sseConn.setRequestProperty("Accept", "text/event-stream")
        sseConn.setRequestProperty("Last-Event-ID", lastEventId)
        
        val sseStatus = sseConn.responseCode
        if (sseStatus != 200) {
            throw RuntimeException("Error suscribiéndose a eventos: $sseStatus")
        }

        sseConn.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("data: ")) continue
                val data = line.removePrefix("data: ").trim()

                // Filter by our promptId.
                val eventPromptId = extractString(data, "promptId")
                if (eventPromptId != promptId) continue

                val eventType = extractString(data, "type")
                when (eventType) {
                    "session_update" -> handleSessionUpdate(data, onChunk)
                    "turn_complete" -> {
                        println("[QwenClient] Turno completado")
                        break
                    }
                    "turn_error" -> {
                        val msg = extractString(data, "message") ?: "Error en el turno"
                        throw RuntimeException(msg)
                    }
                }
            }
        }
    }

    private fun handleSessionUpdate(data: String, onChunk: (StreamChunk) -> Unit) {
        val updateType = extractString(data, "sessionUpdate") ?: return
        when (updateType) {
            "agent_message_chunk" -> {
                val text = extractContentText(data)
                if (text != null) onChunk(StreamChunk(MessageType.CONTENT, text))
            }
            "agent_thought_chunk" -> {
                val text = extractContentText(data)
                if (text != null) onChunk(StreamChunk(MessageType.REASONING, text))
            }
            "tool_call" -> {
                val title = extractString(data, "title")
                val args = extractRawInput(data)
                if (title != null) onChunk(StreamChunk(MessageType.TOOL_CALL, args ?: "", title))
            }
            // Ignore user_message_chunk, available_commands_update, usage_update, etc.
        }
    }

    // --- JSON extraction helpers (regex-based, no library dependency) ---

    private fun extractString(json: String, key: String): String? {
        val regex = "\"$key\"\\s*:\\s*\"([^\"]+)\"".toRegex()
        return regex.find(json)?.groupValues?.get(1)
    }

    private fun extractLong(json: String, key: String): Long? {
        val regex = "\"$key\"\\s*:\\s*(\\d+)".toRegex()
        return regex.find(json)?.groupValues?.get(1)?.toLongOrNull()
    }

    /** Extracts the text field from a content object: "content":{"text":"..."}. */
    private fun extractContentText(json: String): String? {
        val marker = "\"content\":{\"text\":\""
        val idx = json.indexOf(marker)
        if (idx == -1) return null
        val start = idx + marker.length
        val sb = StringBuilder()
        var i = start
        while (i < json.length) {
            when {
                json[i] == '\\' && i + 1 < json.length -> {
                    when (json[i + 1]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        'u' -> {
                            if (i + 5 < json.length) {
                                val hex = json.substring(i + 2, i + 6)
                                val cp = hex.toIntOrNull(16)
                                if (cp != null) sb.append(Character.toChars(cp))
                                i += 6
                                continue
                            }
                        }
                        else -> { sb.append(json[i]); sb.append(json[i + 1]) }
                    }
                    i += 2
                }
                json[i] == '"' -> break
                else -> { sb.append(json[i]); i++ }
            }
        }
        return sb.toString()
    }

    /** Extracts the rawInput JSON object from a tool_call event. */
    private fun extractRawInput(json: String): String? {
        val marker = "\"rawInput\":"
        val idx = json.indexOf(marker)
        if (idx == -1) return null
        val start = idx + marker.length
        var depth = 0
        var i = start
        while (i < json.length) {
            when (json[i]) {
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return json.substring(start, i + 1) }
            }
            i++
        }
        return null
    }

    private fun escapeJson(s: String): String {
        return s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }
}