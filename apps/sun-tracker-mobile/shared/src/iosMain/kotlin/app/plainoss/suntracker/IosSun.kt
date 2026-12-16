package app.plainoss.suntracker

import app.plainoss.suntracker.data.InMemoryPlaceStore
import app.plainoss.suntracker.data.LocationResult
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.data.SETTINGS_FILE_NAME
import app.plainoss.suntracker.data.SavedSettings
import app.plainoss.suntracker.data.openPlaceStore
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.geo.TimeZoneMap
import app.plainoss.suntracker.geo.TimeZoneResolver
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.SunController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.datetime.TimeZone
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Exception thrown when iOS geocoding or place search fails so [SunController] surfaces [SearchState.Failed]. */
class PlaceLookupException(message: String) : Exception(message)

/**
 * Callback bridge implemented in Swift using MapKit (`MKLocalSearch`, `MKReverseGeocodingRequest`)
 * and `CLLocationManager`, adapted to [PlaceLookup] inside Kotlin.
 */
interface IosPlaceLookupBridge {
    val canSearchAddresses: Boolean
    fun hasLocationPermission(): Boolean
    fun currentPlace(completion: (LocationResult) -> Unit)
    fun search(query: String, completion: (List<Place>?, String?) -> Unit)
    fun placeAt(point: GeoPoint, completion: (Place) -> Unit)
}

private class IosPlaceLookupAdapter(private val bridge: IosPlaceLookupBridge) : PlaceLookup {
    override val canSearchAddresses: Boolean get() = bridge.canSearchAddresses

    override fun hasLocationPermission(): Boolean = bridge.hasLocationPermission()

    override suspend fun currentPlace(): LocationResult = suspendCancellableCoroutine { cont ->
        bridge.currentPlace { result ->
            if (cont.isActive) cont.resume(result)
        }
    }

    override suspend fun search(query: String): List<Place> = suspendCancellableCoroutine { cont ->
        bridge.search(query) { places, error ->
            if (!cont.isActive) return@search
            if (error != null) {
                cont.resumeWithException(PlaceLookupException(error))
            } else {
                cont.resume(places.orEmpty())
            }
        }
    }

    override suspend fun placeAt(point: GeoPoint): Place = suspendCancellableCoroutine { cont ->
        bridge.placeAt(point) { place ->
            if (cont.isActive) cont.resume(place)
        }
    }
}

/**
 * Process-wide iOS entry point holding the single DataStore instance (`<Application Support>/sun_tracker.preferences_pb`),
 * offline `tzmap.bin` time-zone resolver, and [SunController] factory.
 */
@OptIn(ExperimentalForeignApi::class)
object IosSun {
    private val store: PlaceStore by lazy { openPlaceStore(settingsPath()) }

    private val zoneMap: TimeZoneMap? by lazy {
        runCatching {
            val path = NSBundle.mainBundle.pathForResource("tzmap", "bin") ?: return@runCatching null
            NSData.dataWithContentsOfFile(path)?.toByteArray()?.let(::TimeZoneMap)
        }.getOrNull()
    }

    fun createController(bridge: IosPlaceLookupBridge): SunController =
        SunController(
            store = store,
            lookup = IosPlaceLookupAdapter(bridge),
            scope = MainScope(),
        )

    /** Deterministic controller backed by memory and a fixed clock for Xcode previews and snapshot tests. */
    fun createPreviewController(
        bridge: IosPlaceLookupBridge,
        initial: SavedSettings = SavedSettings(),
        epochMillis: Long,
    ): SunController = SunController(
        store = InMemoryPlaceStore(initial),
        lookup = IosPlaceLookupAdapter(bridge),
        scope = MainScope(),
        clock = { epochMillis },
        startTicker = false,
    )

    /** Resolves an IANA time zone using the bundled offline `tzmap.bin` quadtree, falling back to [TimeZoneResolver]. */
    fun zoneFor(point: GeoPoint, countryCode: String?): String {
        val mapped = zoneMap?.zoneAt(point)
        if (mapped != null && runCatching { TimeZone.of(mapped) }.isSuccess) return mapped
        return TimeZoneResolver.resolve(point, countryCode)
    }

    /** `Library/Application Support/sun_tracker.preferences_pb`, preserving existing user settings. */
    fun settingsPath(): String {
        val dir = NSFileManager.defaultManager.URLForDirectory(
            directory = NSApplicationSupportDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null,
        )
        return requireNotNull(dir?.URLByAppendingPathComponent(SETTINGS_FILE_NAME)?.path) {
            "No Application Support directory"
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}
