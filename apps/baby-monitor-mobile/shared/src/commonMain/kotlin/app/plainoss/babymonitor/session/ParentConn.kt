package app.plainoss.babymonitor.session

/**
 * Where a monitoring parent phone stands with its baby phone, decided from the server's answer (about a second after
 * Start) rather than after a fixed wait. There is always exactly one, and each has its own words, colour and picture.
 */
sealed interface ParentConn {
    /** The first moments: waiting for the server's answer. */
    data object Checking : ParentConn

    /** Sound or status arrives from the baby phone: the only state that may look green. */
    data object Monitoring : ParentConn

    /** Monitoring, but nothing arrived for a few seconds: "Checking connection…". */
    data object Gap : ParentConn

    /**
     * Not monitored yet this session, and the baby phone isn't listening (stopped, closed, on its pairing screen), since
     * [since] (this phone's clock) if known. The start screen only offers Start while it listens, so this is the rare
     * case: it stopped in the second after Start, or this phone switched to it, started right after pairing or after
     * an interrupted session.
     */
    data class Off(val since: Long?) : ParentConn

    /** It was monitored this session, and someone stopped the baby phone on purpose at [at]. No alarm. */
    data class Stopped(val at: Long) : ParentConn

    /**
     * Not monitored yet this session, and the baby phone was listening until [since] (this phone's clock) but went
     * away without being stopped: it lost its power or network, or the app there ended. Nobody needs to start it, so
     * the screen says to check it rather than to tap Start listening. No alarm, as nothing was monitored.
     */
    data class Unreachable(val since: Long) : ParentConn

    /**
     * This phone has no internet (or can't reach the service): the baby phone may still be listening. When it happens
     * mid-session, the connection-lost alarm still sounds at [alarmAt]; before the first connection it is null (no alarm).
     */
    data class ThisPhoneOffline(val alarmAt: Long? = null) : ParentConn {
        fun alarming(now: Long): Boolean = alarmAt != null && now >= alarmAt
    }

    /** It was monitoring and the link dropped at [since]; the alarm sounds at [alarmAt] unless it's back. */
    data class Dropped(val since: Long) : ParentConn {
        val alarmAt: Long get() = since + ParentEngine.LOST_AFTER_MS
    }

    /** Dropped for [ParentEngine.LOST_AFTER_MS] or more: the alarm. */
    data class Lost(val since: Long) : ParentConn

    /** The baby phone unpaired this phone (or deleted its room): it must be paired again. No alarm. */
    data object Unpaired : ParentConn

    /** Sound arrives: the monitor screen shows, never a state screen. */
    val monitoring: Boolean get() = this == Monitoring || this == Gap
}

/** How a baby phone stands, as a parent phone sees it before (or without) monitoring it. */
sealed interface BabyPhoneStatus {
    /** Not known yet: asking the server, or this phone is offline and will ask once it's back. */
    data object Checking : BabyPhoneStatus

    /** The baby phone is running ("Listening"): the only state in which the start screen offers Start. */
    data object Listening : BabyPhoneStatus

    /**
     * It isn't running: stopped, closed, or open on its pairing screen. [since] (this phone's clock) when it was last
     * connected, if known: "Not listening · since 22:14".
     */
    data class NotListening(val since: Long?) : BabyPhoneStatus

    /**
     * It was listening until [since] (this phone's clock), not long ago, and went away without being stopped (no
     * power or network, or the app there ended): "Can't reach · since 22:14".
     */
    data class Unreachable(val since: Long) : BabyPhoneStatus

    /** This phone is online, but the server didn't answer in time ("Couldn't check"): asked again shortly. */
    data object Unknown : BabyPhoneStatus
}
