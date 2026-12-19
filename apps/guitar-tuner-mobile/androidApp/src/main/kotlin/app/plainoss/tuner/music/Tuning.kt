package app.plainoss.tuner.music

enum class Instrument(val minStrings: Int, val maxStrings: Int) {
    Guitar(6, 12), Bass(4, 6), Ukulele(4, 4);

    /** Lowest note this instrument's presets reach, used to size the analysis window. */
    val needsLongWindow: Boolean get() = this == Bass
}

/**
 * A tuning: MIDI notes listed from the lowest-sounding string position (string 6 on a guitar)
 * to the highest position. Ukulele high-G tunings are re-entrant, so notes need not ascend.
 */
data class Tuning(
    val id: String,
    val name: String,
    val instrument: Instrument,
    val notes: List<Int>,
    val custom: Boolean = false,
) {
    init {
        require(notes.isNotEmpty()) { "A tuning needs at least one string" }
        require(notes.all { it in 12..108 }) { "Notes must be MIDI 12..108" }
    }

    val strings: Int get() = notes.size

    /** String number as players count it: the highest string position is string 1. */
    fun stringNumber(index: Int): Int = strings - index
}

/** Built-in tunings. Names are proper nouns shared across languages. */
object Tunings {
    val guitar = listOf(
        Tuning("std", "Standard", Instrument.Guitar, listOf(40, 45, 50, 55, 59, 64)),
        Tuning("dropd", "Drop D", Instrument.Guitar, listOf(38, 45, 50, 55, 59, 64)),
        Tuning("half", "Half step down", Instrument.Guitar, listOf(39, 44, 49, 54, 58, 63)),
        Tuning("dstd", "D Standard", Instrument.Guitar, listOf(38, 43, 48, 53, 57, 62)),
        Tuning("dropc", "Drop C", Instrument.Guitar, listOf(36, 43, 48, 53, 57, 62)),
        Tuning("dadgad", "DADGAD", Instrument.Guitar, listOf(38, 45, 50, 55, 57, 62)),
        Tuning("openg", "Open G", Instrument.Guitar, listOf(38, 43, 50, 55, 59, 62)),
        Tuning("opend", "Open D", Instrument.Guitar, listOf(38, 45, 50, 54, 57, 62)),
        Tuning("opene", "Open E", Instrument.Guitar, listOf(40, 47, 52, 56, 59, 64)),
        Tuning("openc", "Open C", Instrument.Guitar, listOf(36, 43, 48, 55, 60, 64)),
        Tuning("std7", "7-string standard", Instrument.Guitar, listOf(35, 40, 45, 50, 55, 59, 64)),
    )
    val bass = listOf(
        Tuning("bass4", "Standard 4-string", Instrument.Bass, listOf(28, 33, 38, 43)),
        Tuning("bass5", "Standard 5-string", Instrument.Bass, listOf(23, 28, 33, 38, 43)),
        Tuning("bass6", "Standard 6-string", Instrument.Bass, listOf(23, 28, 33, 38, 43, 48)),
        Tuning("bassdropd", "Drop D", Instrument.Bass, listOf(26, 33, 38, 43)),
        Tuning("basshalf", "Half step down", Instrument.Bass, listOf(27, 32, 37, 42)),
    )
    val ukulele = listOf(
        Tuning("uke", "Standard (high G)", Instrument.Ukulele, listOf(67, 60, 64, 69)),
        Tuning("ukelow", "Low G", Instrument.Ukulele, listOf(55, 60, 64, 69)),
        Tuning("ukeD", "D tuning", Instrument.Ukulele, listOf(69, 62, 66, 71)),
        Tuning("ukebari", "Baritone", Instrument.Ukulele, listOf(50, 55, 59, 64)),
    )
    val all: List<Tuning> = guitar + bass + ukulele
    val default: Tuning = guitar.first()

    fun presets(instrument: Instrument): List<Tuning> = all.filter { it.instrument == instrument }

    fun find(id: String, custom: List<Tuning> = emptyList()): Tuning? =
        all.firstOrNull { it.id == id } ?: custom.firstOrNull { it.id == id }
}

/**
 * Line-based text codec for custom tunings: `id|instrument|notes,comma,separated|name`.
 * The name comes last so it may contain any character except a newline.
 */
object TuningCodec {
    fun encode(tunings: List<Tuning>): String = tunings.joinToString("\n") { t ->
        "${t.id}|${t.instrument.name}|${t.notes.joinToString(",")}|${t.name.replace('\n', ' ').replace('\r', ' ')}"
    }

    fun decode(text: String): List<Tuning> = text.lineSequence().mapNotNull { line ->
        val parts = line.split('|', limit = 4)
        if (parts.size != 4) return@mapNotNull null
        val instrument = Instrument.entries.firstOrNull { it.name == parts[1] } ?: return@mapNotNull null
        val notes = parts[2].split(',').mapNotNull { it.trim().toIntOrNull() }
        if (notes.isEmpty() || notes.any { it !in 12..108 } || parts[0].isBlank()) return@mapNotNull null
        Tuning(parts[0], parts[3], instrument, notes, custom = true)
    }.toList()
}
