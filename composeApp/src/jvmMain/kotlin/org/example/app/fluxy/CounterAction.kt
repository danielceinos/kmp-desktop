package org.example.app.fluxy

import com.hoopcarpool.fluxy.BaseAction

data class IncrementAction(val amount: Int = 1) : BaseAction
data class DecrementAction(val amount: Int = 1) : BaseAction