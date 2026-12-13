package org.example.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.hoopcarpool.fluxy.Dispatcher
import org.example.app.fluxy.ChatController
import org.example.app.fluxy.ChatStore
import org.example.app.fluxy.SendMessageAction

fun main() = application {
    // Start the Qwen Code daemon and keep it alive for the app's lifetime.
    val daemon = remember { QwenDaemon() }
    Runtime.getRuntime().addShutdownHook(Thread { daemon.stop() })

    // Fluxy wiring lives on the JVM side. The dispatcher owns the stores and
    // delivers every dispatched action to them.
    val dispatcher = remember { Dispatcher() }
    val controller = remember { ChatController(dispatcher, daemon) }
    val chatStore = remember { ChatStore(controller) }

    // Configuring the store list runs each store's init() exactly once.
    LaunchedEffect(chatStore, dispatcher) {
        dispatcher.stores = listOf(chatStore)
    }

    // The UI observes the store's state flow. Any reducer change re-renders the app.
    val state by chatStore.flow().collectAsState(initial = chatStore.state)

    Window(
        onCloseRequest = ::exitApplication,
        title = "Chat IA Local",
    ) {
        App(
            state = state,
            onSend = { text ->
                // UI only dispatches the action. The store will invoke the controller.
                dispatcher.dispatch(SendMessageAction(text))
            },
        )
    }
}