package app.plainoss.babymonitor.session

import app.plainoss.babymonitor.night.LinkStatus
import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.HeardSound
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.SessionState

enum class CallState { OFF, CONNECTING, LIVE }

data class AlertUi(val startedAt: Long, val test: Boolean, val mode: AlertMode = AlertMode.CRYING, val acknowledged: Boolean = false)

data class ParentUi(
    /** Where this phone stands with the baby phone: what the screen and the notification say. */
    val conn: ParentConn = ParentConn.Checking,
    val link: LinkStatus = LinkStatus.Degraded(0),
    val signalUp: Boolean = false,
    /** The phone itself has a network (from the OS). */
    val networkUp: Boolean = true,
    /** The link to the nursery has been up at least once this session (no warnings while first connecting). */
    val everConnected: Boolean = false,
    val nurseryOnline: Boolean = false,
    val lastHeardAt: Long = 0,
    val state: SessionState = SessionState.QUIET,
    val stateSince: Long = 0,
    val level: Float = 0f,
    val battery: Int = -1,
    val charging: Boolean = false,
    val cameraOn: Boolean = false,
    val light: NightLight = NightLight.OFF,
    /** The nursery films with its front camera; it can switch cameras; it has a flashlight. */
    val nurseryFront: Boolean = false,
    val canFlip: Boolean = false,
    val hasTorch: Boolean = false,
    val alert: AlertUi? = null,
    val snoozedUntil: Long = 0,
    val call: CallState = CallState.OFF,
    val hearing: Boolean = false,
    /**
     * The nursery plays here only because of an alert (during it and for a while after, in "Alerts"): the monitor offers
     * to stop it ([ParentEngine.stopAlertSound]).
     */
    val alertSound: Boolean = false,
    val relayed: Boolean = false,
    val roundTripMs: Int? = null,
    val watching: Boolean = false,
    /** Sound turned on from the video's speaker button; only for this viewing. Watching alone keeps the listening mode. */
    val videoSound: Boolean = false,
    val videoActive: Boolean = false,
    val videoPinned: Boolean = false,
    val videoEndsAt: Long = 0,
    /** When Watch was turned on, to tell "starting" from "no camera". */
    val videoRequestedAt: Long = 0,
    val talking: Boolean = false,
    /** How loud the nursery plays on this phone (1 = as received). */
    val listenVolume: Float = 1.5f,
    /** When the flashlight turns itself off (this phone's clock; 0 = off). */
    val torchOffAt: Long = 0,
    /** The baby phone reports it can't hear crying: no alerts will come until it's fixed. */
    val nurseryProblem: NurseryProblem? = null,
    /** A command was sent and the nursery hasn't confirmed it yet (until this time): show "Sending…". */
    val sending: Long = 0,
    /** The nursery's sound is muted on this phone until this time (e.g. while walking to the nursery); 0 = not muted. */
    val mutedUntil: Long = 0,
    /** The mute came from "I'm going": the parent is in the nursery, so a new cry only chimes until [mutedUntil]. */
    val goingMute: Boolean = false,
    val mode: ListenMode = ListenMode.ALERTS_ONLY,
    /** What the baby phone alerts for ([ParentEngine.setAlertMode]). */
    val alertMode: AlertMode = AlertMode.CRYING,
    val startedAt: Long = 0,
    val events: List<NightEvent> = emptyList(),
    val lowBattery: Boolean = false,
    val unpaired: Boolean = false,
    val securityProblem: Boolean = false,
    /** Platform handle of the remote video for the UI. */
    val videoHandle: Any? = null,
    /**
     * The nursery's sound howled through this phone (it is near the nursery), so it plays at this volume instead of
     * [listenVolume] for a while ([HowlGuard]), coming back up by itself. Null when it plays as the parent set it.
     */
    val loweredVolume: Float? = null,
    /**
     * While this phone's monitor screen shows it ([ParentEngine.setHearsShown]): what the nursery hears. Null until the
     * nursery reports it.
     */
    val hears: Heard? = null,
    /**
     * While this phone also shows the details ([ParentEngine.setHearsDetailShown]): the sounds the nursery's classifier
     * hears most, best first (name them with [app.plainoss.babymonitor.noise.YamnetLabels]). Null until reported.
     */
    val top: List<HeardSound>? = null,
) {
    /**
     * Whether the screen and the notification say the sound is off here. A manual mute always shows; the mute from
     * "I'm going" only while sound would otherwise play, so "Alert on crying" looks like itself again once the alert
     * is over (a new cry still only chimes until [mutedUntil]).
     */
    fun soundMuted(now: Long): Boolean = now < mutedUntil && (!goingMute || hearing)
}
