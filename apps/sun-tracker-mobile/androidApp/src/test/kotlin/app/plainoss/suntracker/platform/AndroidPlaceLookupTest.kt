package app.plainoss.suntracker.platform

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

class AndroidPlaceLookupTest {
    @Test
    fun callbackErrorPropagatesAsFailure() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val error = assertFailsWith<IOException> {
            GeocodeBridge.run(timeoutMillis = 5_000, dispatcher = dispatcher) { done ->
                done(Result.failure(IOException("Service not available")))
            }
        }
        assertEquals("Service not available", error.message)
    }

    @Test
    fun synchronousExceptionPropagatesAsFailure() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        assertFailsWith<IOException> {
            GeocodeBridge.run(timeoutMillis = 5_000, dispatcher = dispatcher) { _ ->
                throw IOException("Network offline")
            }
        }
    }

    @Test
    fun timeoutPropagatesAsIOException() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        assertFailsWith<IOException> {
            GeocodeBridge.run(timeoutMillis = 50, dispatcher = dispatcher) { _ ->
                // Never invokes done callback -> triggers timeout.
            }
        }
    }

    @Test
    fun cancellationIsNotSwallowed() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        assertFailsWith<CancellationException> {
            GeocodeBridge.run(timeoutMillis = 5_000, dispatcher = dispatcher) { _ ->
                throw CancellationException("Cancelled")
            }
        }
    }
}
