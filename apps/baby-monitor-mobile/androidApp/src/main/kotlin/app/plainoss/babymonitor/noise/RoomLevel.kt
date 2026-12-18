package app.plainoss.babymonitor.noise

import kotlin.concurrent.Volatile
import kotlin.math.max

/**
 * How loud the nursery usually is, for [app.plainoss.babymonitor.protocol.AlertMode.ANY_SOUND]: a fan or white noise
 * running all night becomes the room's usual level instead of alerting all night.
 *
 * - Each second ([FRAMES_PER_S] frames from [LevelMeter]) has a loud part (its [LOUD_PART] frame) and a floor (its
 *   [FLOOR_PART] frame: the pauses, even between cries).
 * - The usual level is the [USUAL_PART] of the floors over the last [WINDOW_S] seconds, never below [QUIETEST_DB]
 *   (a phone's own noise floor), so a steady new sound takes over within a few minutes while a cry with pauses
 *   doesn't. Each second is compared with the usual level before it.
 * - Nothing is compared for the first [WARMUP_S] seconds.
 *
 * One thread feeds frames ([addFrame], the audio thread) and one reads ([takeSeconds], the classifier's).
 */
class RoomLevel {
    private val frames = FloatArray(FRAMES_PER_S)
    private var frameCount = 0
    private val floors = FloatArray(WINDOW_S)
    private var floorCount = 0
    private var nextFloor = 0
    private var seconds = 0

    /** The usual level, dBFS (null until the first second). */
    @Volatile var usualDb: Float? = null
        private set

    /** Each finished second's loud part above the usual level, in a ring the reader catches up on. */
    private val above = FloatArray(RING)
    @Volatile private var written = 0L
    private var read = 0L

    /** One 20 ms frame's level in dBFS. */
    fun addFrame(db: Float) {
        frames[frameCount++] = db
        if (frameCount < FRAMES_PER_S) return
        frameCount = 0
        frames.sort()
        val loud = frames[(FRAMES_PER_S * LOUD_PART).toInt()]
        val floor = frames[(FRAMES_PER_S * FLOOR_PART).toInt()]
        val usual = usualDb
        floors[nextFloor] = floor
        nextFloor = (nextFloor + 1) % WINDOW_S
        if (floorCount < WINDOW_S) floorCount++
        usualDb = max(floors.copyOf(floorCount).apply { sort() }[((floorCount - 1) * USUAL_PART).toInt()], QUIETEST_DB)
        if (++seconds <= WARMUP_S || usual == null) return
        val w = written
        above[(w % RING).toInt()] = loud - usual
        written = w + 1
    }

    /**
     * The seconds finished since the last call, oldest first, each in dB above the usual level (empty when none did:
     * the classifiers ask twice a second). Each second is handed out once.
     */
    fun takeSeconds(): FloatArray {
        val w = written
        val from = max(read, w - RING)
        read = w
        return FloatArray((w - from).toInt()) { above[((from + it) % RING).toInt()] }
    }

    companion object {
        /** 20 ms frames. */
        const val FRAMES_PER_S = 50
        const val LOUD_PART = 0.9f
        const val FLOOR_PART = 0.1f
        const val USUAL_PART = 0.2f
        const val WINDOW_S = 180
        const val WARMUP_S = 5
        const val QUIETEST_DB = -60f
        private const val RING = 16
    }
}
