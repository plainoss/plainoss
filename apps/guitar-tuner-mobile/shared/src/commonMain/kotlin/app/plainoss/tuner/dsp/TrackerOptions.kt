package app.plainoss.tuner.dsp

/**
 * Optional noise-robustness stages of [PitchTracker]. The defaults are the shipping behaviour;
 * the recorded noise bench switches stages on one by one to measure each.
 *
 * - [compression]: exponent applied to the (noise-subtracted) power spectrum before the
 *   autocorrelation, the "generalized autocorrelation" of Tolonen & Karjalainen (2000).
 *   1.0 is the plain autocorrelation; 0.5 (magnitude) to 0.67 whitens the spectrum so a few
 *   strong partials or narrow-band noise do not dominate the lag function.
 * - [learnRoom]: learn any steady room sound (fan, traffic, tap, chatter floor), not only
 *   mains hum, while no note is held, and subtract it from later frames.
 * - [oversubtract]: multiple of the learned room spectrum that is subtracted.
 * - [preferTargets]: when the tracker knows the strings ([PitchTracker.targetsHz]), pick the
 *   strongest key maximum near a string instead of the first strong one anywhere.
 * - [harmonicGate]: minimum share of the spectrum (in band) that the candidate's harmonics
 *   must explain; 0 disables the gate.
 * - [roomGuardDb]: with [learnRoom], only learn frames at most this much louder than the room
 *   learned so far (a missed pluck is louder than the room); 0 disables the guard.
 * - [roomMinTracking]: learn the room spectrum like a minimum tracker (falls fast, rises
 *   slowly), so passing voices or notes are not learned as room.
 * - [priorHard]: with [preferTargets], frames whose pitch is not near any target carry no pitch.
 * - [roomSteadyDb]: with [learnRoom], only learn once the room has been unclear for
 *   [ROOM_RUN_SECONDS] with a level wandering less than this (mean absolute deviation, dB):
 *   fans, traffic and taps qualify, voices and music do not. 0 disables the check.
 * - [offTargetConfirmHops]: with targets known, a pitch away from every string must hold this
 *   many consecutive hops to start or switch to a note (big retunes still show, brief voices
 *   and other instruments do not); 0 disables.
 * - [minEnergyLeft]: a frame whose power is mostly the learned background (less than this share
 *   left after subtraction) carries no pitch; what is left is subtraction residue.
 * - [startConfirmHops]: consecutive hops within [START_CENTS] needed to start a note (1 starts at
 *   once); steady strings pass, gliding speech does not.
 */
data class TrackerOptions(
    val compression: Double = 1.0,
    val learnRoom: Boolean = false,
    val oversubtract: Double = 1.0,
    val preferTargets: Boolean = false,
    val harmonicGate: Double = 0.0,
    val roomGuardDb: Double = 0.0,
    val roomMinTracking: Boolean = false,
    val priorHard: Boolean = false,
    val startConfirmHops: Int = 1,
    val roomSteadyDb: Double = 0.0,
    val offTargetConfirmHops: Int = 0,
    val minEnergyLeft: Double = 0.05,
) {
    companion object {
        /**
         * What the app runs: learn steady rooms and prefer the tuning's strings. On the recorded
         * noise bench (NSynth guitar and bass in eight real or assembled rooms) this keeps clean
         * results and, at 5 dB SNR, raises notes locked from 73 % to 86 % and halves wrong notes.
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
    }
}
