package org.example.app.fluxy

import com.hoopcarpool.fluxy.BaseAction

data class SendMessageAction(val text: String) : BaseAction
data class AppendChunkAction(
    val chunk: String,
    val type: MessageType = MessageType.CONTENT,
    val toolCallName: String? = null,
) : BaseAction
class ResponseCompletedAction : BaseAction
data class ErrorAction(val message: String) : BaseAction
class ClearErrorAction : BaseAction
data class ContextUpdateAction(val totalTokens: Int?, val usedTokens: Int?) : BaseAction