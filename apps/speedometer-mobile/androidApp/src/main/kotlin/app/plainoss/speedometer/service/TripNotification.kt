package app.plainoss.speedometer.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.plainoss.speedometer.MainActivity
import app.plainoss.speedometer.R
import app.plainoss.speedometer.format.FormatStrings
import app.plainoss.speedometer.format.SpeedFormat
import app.plainoss.speedometer.location.LocationPermissions
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import java.util.Locale

/** The foreground-service notification (speed, limit, trip distance; Stop and Open) and trip messages. */
class TripNotification(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private var lastText: String? = null

    private val format: SpeedFormat by lazy {
        val tag = (context.resources.configuration.locales[0] ?: Locale.getDefault()).toLanguageTag()
        val strings = FormatStrings(
            kmh = context.getString(R.string.unit_kmh),
            mph = context.getString(R.string.unit_mph),
            knots = context.getString(R.string.unit_knots),
            km = context.getString(R.string.unit_km),
            mi = context.getString(R.string.unit_mi),
            nmi = context.getString(R.string.unit_nmi),
            m = context.getString(R.string.unit_m),
            ft = context.getString(R.string.unit_ft),
            valueUnit = context.getString(R.string.format_value_unit),
            heading = context.getString(R.string.format_heading),
            compass = context.resources.getStringArray(R.array.compass_points_8).toList(),
        )
        SpeedFormat(strings, tag)
    }

    init {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(CHANNEL_LIVE, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(context.getString(R.string.notification_channel_live))
                    .setDescription(context.getString(R.string.notification_channel_live_description))
                    .setShowBadge(false)
                    .build(),
                NotificationChannelCompat.Builder(CHANNEL_TRIPS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.notification_channel_trips))
                    .setDescription(context.getString(R.string.notification_channel_trips_description))
                    .build(),
            ),
        )
    }

    /** The ongoing notification for [state]. */
    fun build(state: SpeedState, floatShowing: Boolean): Notification {
        val title = context.getString(
            when {
                floatShowing -> R.string.notification_float_running
                state.trip.status == TripStatus.Paused || state.autoPaused -> R.string.notification_trip_paused
                else -> R.string.notification_trip_recording
            },
        )
        val unit = state.settings.unit
        val speed = format.speed(state.displaySpeed, unit)
        val distance = format.distance(state.tripStats.distanceM, unit.distanceUnit)
        val limit = state.settings.limitInUnit
        val text = if (limit != null) {
            context.getString(R.string.notification_text_limit, speed, format.int(limit), distance)
        } else {
            context.getString(R.string.notification_text, speed, distance)
        }
        lastText = title + text
        return NotificationCompat.Builder(context, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_stat_speed)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(R.string.notification_stop), TripService.stopIntent(context))
            .addAction(0, context.getString(R.string.notification_open), openIntent())
            .build()
    }

    /** Re-posts the ongoing notification when its text changed. */
    @SuppressLint("MissingPermission") // Checked by canPostNotifications.
    fun update(state: SpeedState, floatShowing: Boolean) {
        val previous = lastText
        val notification = build(state, floatShowing)
        if (lastText == previous || !LocationPermissions.canPostNotifications(context)) return
        manager.notify(ID_LIVE, notification)
    }

    /** One-off message after the service ended a trip on its own. */
    @SuppressLint("MissingPermission") // Checked by canPostNotifications.
    fun showTripEnded(finished: FinishedTrip?, state: SpeedState) {
        if (!LocationPermissions.canPostNotifications(context)) return
        val text = if (finished?.savedId != null) {
            context.getString(
                R.string.notification_trip_ended_saved,
                format.distance(finished.summary.distanceM, state.settings.unit.distanceUnit),
            )
        } else {
            context.getString(R.string.notification_trip_ended_unsaved)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_TRIPS)
            .setSmallIcon(R.drawable.ic_stat_speed)
            .setContentTitle(context.getString(R.string.notification_trip_ended))
            .setContentText(text)
            .setContentIntent(openIntent())
            .setAutoCancel(true)
            .build()
        manager.notify(ID_TRIP_ENDED, notification)
    }

    private fun openIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_OPEN,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL_LIVE = "live_speed"
        const val CHANNEL_TRIPS = "trips"
        const val ID_LIVE = 1
        const val ID_TRIP_ENDED = 2
        private const val REQUEST_OPEN = 1
    }
}
