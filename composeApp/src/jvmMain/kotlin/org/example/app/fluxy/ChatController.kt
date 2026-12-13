package org.example.app.fluxy

import com.hoopcarpool.fluxy.Dispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.example.app.LlamaClient

/**
 * Controller that handles HTTP requests to the llama.cpp server.
 *
 * This controller is invoked by the [ChatStore] when a [SendMessageAction] is received.
 * It streams the response and dispatches [AppendChunkAction] and [ResponseCompletedAction]
 * as chunks arrive.
 */
class ChatController(
    private val dispatcher: Dispatcher,
    private val baseUrl: String = "http://127.0.0.1:8888",
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = LlamaClient(baseUrl)

    /**
     * Sends the conversation to the server and streams the response.
     *
     * @param messages The conversation history to send.
     *
     * This method is called by the [ChatStore] after a [SendMessageAction] is processed.
     */
    fun send(messages: List<ChatMessage>) {
        scope.launch {
            try {
                println("[ChatController] Iniciando envío de mensaje")
                println("[ChatController] Enviando ${messages.size} mensajes al servidor")
                
                client.streamChat(messages) { chunk ->
                    println("[ChatController] Recibido chunk: '$chunk'")
                    dispatcher.dispatch(AppendChunkAction(chunk))
                }
                
                println("[ChatController] Respuesta completada")
                dispatcher.dispatch(ResponseCompletedAction())
            } catch (e: Exception) {
                println("[ChatController] ERROR: ${e.message}")
                println("[ChatController] Tipo: ${e.javaClass.simpleName}")
                e.printStackTrace()
                dispatcher.dispatch(ErrorAction(e.message ?: "Error desconocido"))
            }
        }
    }
}