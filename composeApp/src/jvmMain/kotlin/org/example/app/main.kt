package org.example.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.hoopcarpool.fluxy.Dispatcher
import org.example.app.fluxy.CounterStore
import org.example.app.fluxy.DecrementAction
import org.example.app.fluxy.IncrementAction

fun main() = application {
    // Fluxy wiring lives on the JVM side. The dispatcher owns the stores and
    // delivers every dispatched action to them.
    val store = remember { CounterStore() }
    val dispatcher = remember { Dispatcher() }

    // Configuring the store list runs each store's init() exactly once.
    LaunchedEffect(store, dispatcher) {
        dispatcher.stores = listOf(store)
    }

    // The UI observes the store's state flow. Any reducer change re-renders the app.
    val state by store.flow().collectAsState(initial = store.state)

    Window(
        onCloseRequest = ::exitApplication,
        title = "KMP Desktop",
    ) {
        App(
            state = state,
            onIncrement = { dispatcher.dispatch(IncrementAction()) },
            onDecrement = { dispatcher.dispatch(DecrementAction()) },
        )
    }
}
