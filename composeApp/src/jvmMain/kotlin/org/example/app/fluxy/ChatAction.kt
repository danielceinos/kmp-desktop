package org.example.app.fluxy

import com.hoopcarpool.fluxy.BaseAction

data class SendMessageAction(val text: String) : BaseAction
data class AppendChunkAction(val chunk: String) : BaseAction
class ResponseCompletedAction : BaseAction
data class ErrorAction(val message: String) : BaseAction
class ClearErrorAction : BaseAction