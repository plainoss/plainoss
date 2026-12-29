package app.plainoss.suntracker.platform

import android.location.Address
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Bridges callback-based and blocking geocoder calls into suspending Results, propagating failures. */
internal object GeocodeBridge {
    suspend fun run(
        timeoutMillis: Long,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: (done: (Result<List<Address>>) -> Unit) -> Unit,
    ): List<Address> = withContext(dispatcher) {
        val result = withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine<Result<List<Address>>> { cont ->
                try {
                    block { res -> if (cont.isActive) cont.resume(res) }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resume(Result.failure(t))
                }
            }
        } ?: throw IOException("Geocoder timed out")
        result.getOrThrow()
    }
}
