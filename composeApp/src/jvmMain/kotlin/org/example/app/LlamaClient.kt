package org.example.app

import org.example.app.fluxy.ChatMessage
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

/**
 * Client for the llama.cpp server (OpenAI-compatible API).
 *
 * Streams chat completions via Server-Sent Events (SSE).
 */
class LlamaClient(private val baseUrl: String = "http://localhost:8080") {

    private val httpClient = HttpClient.newHttpClient()

    /**
     * Sends a chat request and returns a stream of content chunks.
     *
     * @param messages The conversation history.
     * @param onChunk Called for each content chunk received.
     * @throws Exception if the request fails.
     */
    fun streamChat(messages: List<ChatMessage>, onChunk: (String) -> Unit) {
        val messagesJson = messages.joinToString(",") { msg ->
            """{"role":"${msg.role}","content":"${escapeJson(msg.content)}"}"""
        }
        val body = """{"messages":[$messagesJson],"stream":true}"""
        println("[LlamaClient] URL: $baseUrl/v1/chat/completions")
        println("[LlamaClient] Body: $body")

        val request = HttpRequest.newBuilder()
            .uri(URI.create("$baseUrl/v1/chat/completions"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer local")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build()

        println("[LlamaClient] Enviando request...")
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
        println("[LlamaClient] Status code: ${response.statusCode()}")

        if (response.statusCode() != 200) {
            val errorBody = response.body().bufferedReader(StandardCharsets.UTF_8).readText()
            println("[LlamaClient] Error body: $errorBody")
            throw RuntimeException("Error del servidor: ${response.statusCode()} - $errorBody")
        }

        println("[LlamaClient] Leyendo stream SSE...")
        response.body().bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
            for (line in lines) {
                println("[LlamaClient] Línea SSE: $line")
                if (line.startsWith("data: ")) {
                    val data = line.removePrefix("data: ").trim()
                    if (data == "[DONE]") {
                        println("[LlamaClient] Stream terminado")
                        break
                    }
                    val content = extractContent(data)
                    if (content != null) {
                        println("[LlamaClient] Contenido extraído: '$content'")
                        onChunk(content)
                    }
                }
            }
        }
    }

    /**
     * Extracts the content field from a JSON chunk.
     * Handles basic escape sequences and optional spaces after the colon.
     */
    private fun extractContent(json: String): String? {
        // Try both "content":" and "content": " (with space)
        val markers = listOf("\"content\":\"", "\"content\": \"")
        var start = -1
        var markerLength = 0
        
        for (marker in markers) {
            val idx = json.indexOf(marker)
            if (idx != -1) {
                start = idx
                markerLength = marker.length
                break
            }
        }
        
        if (start == -1) return null

        val contentStart = start + markerLength
        val sb = StringBuilder()
        var i = contentStart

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
                                val codePoint = hex.toIntOrNull(16)
                                if (codePoint != null) {
                                    sb.append(Character.toChars(codePoint))
                                }
                                i += 6
                                continue
                            }
                        }
                        else -> {
                            sb.append(json[i])
                            sb.append(json[i + 1])
                        }
                    }
                    i += 2
                }
                json[i] == '"' -> break
                else -> {
                    sb.append(json[i])
                    i++
                }
            }
        }

        return sb.toString()
    }

    private fun escapeJson(s: String): String {
        return s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }
}