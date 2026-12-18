package app.plainoss.foundation.mvi

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private data class CounterState(val count: Int = 0)

private sealed interface CounterAction {
    data object Increment : CounterAction
    data class AddAsync(val delta: Int) : CounterAction
    data object Notify : CounterAction
}

private sealed interface CounterEffect {
    data class Announced(val value: Int) : CounterEffect
}

private class CounterStore(scope: CoroutineScope) :
    BaseStore<CounterState, CounterAction, CounterEffect>(CounterState(), scope) {
    override fun handle(action: CounterAction) {
        when (action) {
            CounterAction.Increment -> updateState { it.copy(count = it.count + 1) }
            is CounterAction.AddAsync -> scope.launch {
                updateState { it.copy(count = it.count + action.delta) }
            }
            CounterAction.Notify -> sendEffect(CounterEffect.Announced(currentState.count))
        }
    }
}

class MviStoreTest {
    @Test
    fun dispatchesStateUpdatesAndBufferedEffects() = runTest {
        val store = CounterStore(CoroutineScope(coroutineContext + SupervisorJob()))
        assertEquals(0, store.state.value.count)

        store.dispatch(CounterAction.Increment)
        assertEquals(1, store.state.value.count)

        store.dispatch(CounterAction.Notify)
        assertEquals(CounterEffect.Announced(1), store.effects.first())

        store.dispatch(CounterAction.AddAsync(5))
        testScheduler.advanceUntilIdle()
        assertEquals(6, store.state.value.count)

        store.close()
    }
}
