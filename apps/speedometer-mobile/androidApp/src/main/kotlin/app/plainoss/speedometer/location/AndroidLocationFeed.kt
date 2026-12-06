package app.plainoss.speedometer.location

import android.content.Context
import app.plainoss.speedometer.core.LocationSample
import kotlinx.coroutines.flow.Flow

/** The real feed: GPS provider fixes and GNSS status through LocationManager. */
class AndroidLocationFeed(context: Context) : LocationFeed {
    private val app = context.applicationContext
    private val gps = GpsLocationSource(app)
    private val gnss = GnssMonitor(app)

    override fun access(): LocationAccess = LocationPermissions.access(app)
    override fun isLocationEnabled(): Boolean = LocationPermissions.isLocationEnabled(app)
    override fun fixes(): Flow<LocationSample> = gps.fixes()
    override fun satellites(): Flow<Satellites> = gnss.satellites()
}
