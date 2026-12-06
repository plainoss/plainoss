package app.plainoss.tuner.dsp

/**
 * Optional noise-robustness stages of [PitchTracker]. The defaults are the plain tracker;
 * the app runs [Recommended]. NoiseRobustnessBench measures each stage on recorded notes.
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
 * - [voicingGate]: run the learned string detector ([StringVoicing]) beside the pitch detector
 *   and show a pitch only while it gives a plucked string at least [voicingThreshold]: voices,
 *   music and other instruments are periodic too, but are not strings. A frame it rejects counts
 *   as unclear sound. Mains hum is still recognised and learned as before.
 * - [voicingSemitoneCheck]: with [voicingGate], also drop a pitch more than
 *   [VOICING_SEMITONES] from the semitone the detector hears. A pitch whole octaves away from
 *   it passes when [voicingOctaveOk] (the detector hears pitch class better than octave).
 * - [voicingRescueGate]: only [harmonicRescue] needs the detector's consent; pitches the
 *   autocorrelation finds on its own pass ([voicingGate] covers both).
 *
 * The voicing options are experimental and not in [Recommended]. On the bench, for an open
 * string near pitch, the gate with the semitone check halves the pitches shown in a room of
 * voices or music alone (26 % to 9 %, 45 % to 26 % of hops) and cuts wrong readings while a
 * string plays, but 2 % of clean notes (one synthetic bass) and 4 to 7 % of notes in music at
 * 10 dB and below no longer lock; see the README. [voicingThreshold] was chosen on validation
 * data as the highest that costs nothing on clean notes and at 20 dB there.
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
    val voicingGate: Boolean = false,
    val voicingThreshold: Double = 0.1,
    val voicingSemitoneCheck: Boolean = false,
    val voicingOctaveOk: Boolean = true,
    val voicingRescueGate: Boolean = false,
) {
    companion object {
        /**
         * What the app runs: learn steady rooms and prefer the tuning's strings. On the recorded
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

        const val START_CENTS = 20.0
        const val ROOM_RUN_SECONDS = 0.4
        /** How far a pitch may be from the semitone [StringVoicing] hears (a neighbour, with rounding). */
        const val VOICING_SEMITONES = 1.5
    }
}
