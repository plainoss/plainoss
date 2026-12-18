package app.plainoss.arruler.core

/** Shared history retention limits across Android and iOS. */
object HistoryLimit {
    const val MAX_RECORDS = 200
    const val DEFAULT_RECORDS = 20
    val CHOICES: List<Int> = listOf(20, 50, 100, 200)
}

/** Platform persistence contract for preferences and measurement history. */
interface RulerStorage {
    /** True for history saved before limits existed that is longer than the default limit. */
    val needsHistoryLimitChoice: Boolean

    val historyLimit: Int

    var unit: DistanceUnit

    var angleUnit: AngleUnit

    var permissionAsked: Boolean

    fun loadHistory(): List<MeasurementRecord>

    /** Saves [records], keeping at most [limit] (or the current limit), and deletes unused photos. */
    fun saveHistory(records: List<MeasurementRecord>, limit: Int? = null): List<MeasurementRecord>
}
