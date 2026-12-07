package app.plainoss.tuner.dsp

/**
 * Optional noise-robustness stages of [PitchTracker]. The defaults are the plain tracker;
 * the app runs [StringLed]. NoiseRobustnessBench measures each stage on recorded notes.
 *
 * - [learnRoom]: learn steady room sound (fan, traffic, tap, room tone), not only mains hum,
 *   while no note is held, and subtract it from later frames.
 * - [roomGuardDb]: with [learnRoom], only learn frames at most this much louder than the room
 *   learned so far (a pluck the onset detector missed is louder than the room); 0 disables.
 * - [roomSteadyDb]: with [learnRoom], only learn once the room has been unclear for
 *   [ROOM_RUN_SECONDS] with a level wandering less than this (mean absolute deviation, dB):
 *   fans, traffic and taps qualify, voices and music do not, because subtracting sound that
 *   comes and goes bends the string's spectrum where it is absent. 0 disables the check.
 * - [oversubtract]: multiple of the learned room spectrum that is subtracted.
 * - [minEnergyLeft]: a frame whose power is mostly the learned background (less than this share
 *   left after subtraction) carries no pitch; what is left is subtraction residue.
 * - [preferTargets]: when the tracker knows the strings ([PitchTracker.targetsHz]) and the
 *   strongest period is away from all of them, take the strongest key maximum near a string.
 * - [offTargetConfirmHops]: with strings known, a pitch away from every string must hold this
 *   many consecutive hops to start or switch to a note (big retunes still show, brief voices
 *   and other instruments do not); 0 disables.
 * - [startConfirmHops]: consecutive hops within [START_CENTS] needed to start any note (1 starts
 *   at once); steady strings pass, gliding speech does not.
 * - [harmonicRescue]: with strings known, when the autocorrelation finds no clear pitch, look
 *   for the strings' own harmonics in the spectrum ([StringHarmonics]) and take the best one
 *   whose salience reaches [harmonicMinSalience]. Such a pitch continues the note shown at once
 *   but starts or switches to a note only after [harmonicStartHops] consecutive agreeing hops:
 *   other sounds have partials near a string now and then.
 * - [stringLead]: a learned listener ([StringNet]) leads. It says whether a plucked string is
 *   sounding and near which pitch; the frequency is then measured around that pitch only, from
 *   the clear period if there is one and else from the string's partials ([StringHarmonics]),
 *   however unclear the frame. A note starts after [PitchTracker.LEAD_START_HOPS] hops at
 *   [leadStart] or more, or at [leadAgree] or more with a clear period at the pitch it hears;
 *   it goes on while the listener gives a string [leadKeep] or more, measured around the note
 *   shown. Voices show almost no pitch, music far less, and strings the room buries are found.
 *   A piano or a second guitar is a string to it.
 *
 * Tried on the bench and left out: spectral compression before the autocorrelation
 * (generalized autocorrelation; it flattens MPM's clarity so strings fall under the threshold),
 * a harmonic-share gate (rejects true notes before voices), a minimum-tracking room estimate
 * and a hard string prior (no better than [offTargetConfirmHops], and it hides big retunes).
 */
data class TrackerOptions(
    val learnRoom: Boolean = false,
    val roomGuardDb: Double = 0.0,
    val roomSteadyDb: Double = 0.0,
    val oversubtract: Double = 1.0,
    val minEnergyLeft: Double = 0.05,
    val preferTargets: Boolean = false,
    val offTargetConfirmHops: Int = 0,
    val startConfirmHops: Int = 1,
    val harmonicRescue: Boolean = false,
    val harmonicMinSalience: Double = 4.0,
    val harmonicStartHops: Int = 4,
    val stringLead: Boolean = false,
    val leadStart: Double = 0.6,
    val leadAgree: Double = 0.1,
    val leadKeep: Double = 0.1,
) {
    companion object {
        /**
         * The signal-processing stages the app runs: learn steady rooms and prefer the tuning's strings. On the recorded
         * noise bench (NSynth guitar and bass in eight rooms, 48 kHz), for notes on a string at
         * 5 dB SNR, notes locked rise from 75 % to 92 % and wrong readings fall from 9 % to 4 %;
         * notes off every string lose a little (see the README table).
         */
        val Recommended = TrackerOptions(
            learnRoom = true,
            roomGuardDb = 6.0,
            roomSteadyDb = 1.5,
            preferTargets = true,
            offTargetConfirmHops = 5,
        )

        /**
         * What the app runs: [Recommended] with the learned listener leading ([stringLead]). On the
         * same bench, notes as an open string near pitch at 0 dB SNR: locked 50 % → 81 % in steady noise, 62 % → 86 %
         * among voices, 49 % → 72 % in music; a pitch shown for voices alone 26 % → 1 %, for music
         * alone 46 % → 30 %. Clean notes and 20 dB are unchanged but lock about 0.05 s later.
         */
        val StringLed = Recommended.copy(stringLead = true)

        const val START_CENTS = 20.0
        const val ROOM_RUN_SECONDS = 0.4
    }
}
