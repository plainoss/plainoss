package app.plainoss.tuner.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Unidirectional state container managing immutable state updates and buffered one-off effects. */
abstract class BaseStore<S : Any, A : Any, E : Any>(
    initialState: S,
    protected val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<S> = _state.asStateFlow()

    private val _effects = Channel<E>(Channel.BUFFERED)
    val effects: Flow<E> = _effects.receiveAsFlow()

    protected val currentState: S
        get() = _state.value

    fun dispatch(action: A) {
        handle(action)
    }

    protected abstract fun handle(action: A)

    protected fun updateState(transform: (S) -> S) {
        _state.update(transform)
    }

    protected fun sendEffect(effect: E) {
        if (_effects.trySend(effect).isFailure) {
            scope.launch { _effects.send(effect) }
        }
    }

    open fun close() {
        _effects.close()
        scope.cancel()
    }
}
