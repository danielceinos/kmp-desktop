package org.example.app.fluxy

import com.hoopcarpool.fluxy.Dispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.example.app.QwenClient
import org.example.app.QwenDaemon
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * Controller that handles chat via the Qwen Code daemon.
 *
 * The daemon maintains conversation history, so only the new user message
 * is sent per turn. Context usage is fetched from the llama.cpp server's
 * /health endpoint after each response.
 */
class ChatController(
    private val dispatcher: Dispatcher,
    private val daemon: QwenDaemon,
    private val llamaBaseUrl: String = "http://127.0.0.1:8888",
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client: QwenClient

    init {
        // Start the daemon and create a session.
        val daemonUrl = daemon.start()
        client = QwenClient(daemonUrl)
        client.createSession()
    }

    /**
     * Sends the latest user message to the daemon and streams the response.
     *
     * @param messages The full conversation history (only the last user message is sent).
     */
    fun send(messages: List<ChatMessage>) {
        scope.launch {
            try {
                println("[ChatController] Iniciando envío de mensaje")

                // Only send the last user message; the daemon maintains history.
                val lastUserMessage = messages.lastOrNull { it.role == "user" && it.type == MessageType.CONTENT }
                if (lastUserMessage == null) {
                    println("[ChatController] No hay mensaje de usuario para enviar")
                    return@launch
                }

                println("[ChatController] Enviando mensaje al daemon: '${lastUserMessage.content}'")

                client.streamChat(lastUserMessage.content) { chunk ->
                    println("[ChatController] Recibido chunk (${chunk.type}): '${chunk.content}'")
                    dispatcher.dispatch(
                        AppendChunkAction(
                            chunk = chunk.content,
                            type = chunk.type,
                            toolCallName = chunk.toolCallName,
                        )
                    )
                }

                println("[ChatController] Respuesta completada")
                dispatcher.dispatch(ResponseCompletedAction())

                // Fetch context usage from llama.cpp /health.
                val health = fetchLlamaHealth()
                if (health != null) {
                    println("[ChatController] Contexto: ${health.second}/${health.first} tokens")
                    dispatcher.dispatch(ContextUpdateAction(health.first, health.second))
                }
            } catch (e: Exception) {
                println("[ChatController] ERROR: ${e.message}")
                println("[ChatController] Tipo: ${e.javaClass.simpleName}")
                e.printStackTrace()
                dispatcher.dispatch(ErrorAction(e.message ?: "Error desconocido"))
            }
        }
    }

    /** Fetches context usage from the llama.cpp server's /health endpoint. */
    private fun fetchLlamaHealth(): Pair<Int?, Int?>? {
        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create("$llamaBaseUrl/health"))
                .GET()
                .build()
            val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() != 200) return null

            val body = response.body()
            val contextLength = extractInt(body, "context_length")
            val promptTokens = extractInt(body, "prompt_tokens")
            Pair(contextLength, promptTokens)
        } catch (e: Exception) {
            println("[ChatController] Error al consultar /health: ${e.message}")
            null
        }
    }

    private fun extractInt(json: String, key: String): Int? {
        val regex = "\"$key\"\\s*:\\s*(\\d+)".toRegex()
        return regex.find(json)?.groupValues?.get(1)?.toIntOrNull()
    }
}