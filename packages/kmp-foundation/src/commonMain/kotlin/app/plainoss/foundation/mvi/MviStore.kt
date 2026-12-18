package app.plainoss.foundation.mvi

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

/** Sentinel effect type for stores that do not emit one-off side effects. */
object NoEffect

/**
 * Unidirectional state container shared by Android (Compose) and iOS (SwiftUI + SKIE).
 */
interface Store<S : Any, A : Any, E : Any> {
    val state: StateFlow<S>
    val effects: Flow<E>
    fun dispatch(action: A)
}

/**
 * Base MVI store implementation managing immutable state updates and buffered one-off effects.
 */
abstract class BaseStore<S : Any, A : Any, E : Any>(
    initialState: S,
    protected val scope: CoroutineScope,
) : Store<S, A, E> {
    constructor(initialState: S) : this(
        initialState,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )
    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<S> = _state.asStateFlow()

    private val _effects = Channel<E>(Channel.BUFFERED)
    override val effects: Flow<E> = _effects.receiveAsFlow()

    protected val currentState: S
        get() = _state.value

    final override fun dispatch(action: A) {
        handle(action)
    }

    /** Handles an incoming [action], updating state via [updateState] or emitting [sendEffect]. */
    protected abstract fun handle(action: A)

    protected fun updateState(transform: (S) -> S) {
        _state.update(transform)
    }

    protected fun sendEffect(effect: E) {
        if (_effects.trySend(effect).isFailure) {
            scope.launch { _effects.send(effect) }
        }
    }

    /** Cancels store coroutines and closes the effect channel when the host tears down. */
    open fun close() {
        _effects.close()
        scope.cancel()
    }
}
