package app.plainoss.babymonitor.core

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A tiny lock for short, non-suspending critical sections shared by Android, iOS and the JVM tests (common code has
 * no `synchronized`). Not reentrant: a section must not take it again.
 */
@OptIn(ExperimentalAtomicApi::class)
class SpinLock {
    private val held = AtomicBoolean(false)

    fun <T> withLock(block: () -> T): T {
        while (!held.compareAndSet(expectedValue = false, newValue = true)) Unit
        try {
            return block()
        } finally {
            held.store(false)
        }
    }
}
