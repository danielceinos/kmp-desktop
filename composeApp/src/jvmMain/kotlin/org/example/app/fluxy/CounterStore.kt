package org.example.app.fluxy

import com.hoopcarpool.fluxy.FluxyStore

/**
 * Fluxy store that owns the counter state and registers its reducers.
 *
 * The [Dispatcher] calls [init] once when the store list is configured, so reducers
 * are registered automatically.
 */
class CounterStore : FluxyStore<CounterState>(CounterState()) {

    override fun init() {
        reduce<IncrementAction> {
            state.copy(count = state.count + it.amount).asNewState()
        }
        reduce<DecrementAction> {
            state.copy(count = state.count - it.amount).asNewState()
        }
    }
}
