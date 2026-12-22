package app.plainoss.tuner.music

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TuningCodecTest {
    @Test
    fun roundTrip() {
        val tunings = listOf(
            Tuning("c1", "My | open tuning", Instrument.Guitar, listOf(38, 45, 50, 54, 57, 62), custom = true),
            Tuning("c2", "Re-entrant", Instrument.Ukulele, listOf(67, 60, 64, 69), custom = true),
            Tuning("c3", "Five", Instrument.Bass, listOf(23, 28, 33, 38, 43), custom = true),
        )
        assertEquals(tunings, TuningCodec.decode(TuningCodec.encode(tunings)))
    }

    @Test
    fun newlinesInNamesDoNotBreakLines() {
        val tuning = Tuning("c1", "two\nlines", Instrument.Guitar, listOf(40), custom = true)
        assertEquals(listOf(tuning.copy(name = "two lines")), TuningCodec.decode(TuningCodec.encode(listOf(tuning))))
    }

    @Test
    fun rejectsMalformedLines() {
        val text = listOf(
            "",
            "garbage",
            "id|Guitar|40,45",
            "id|Banjo|40,45|name",
            "id|Guitar|5,45|name",
            "id|Guitar|40,200|name",
            "id|Guitar||name",
            " |Guitar|40|name",
            "ok|Guitar|40,45|Fine",
        ).joinToString("\n")
        val decoded = TuningCodec.decode(text)
        assertEquals(listOf("ok"), decoded.map { it.id })
        assertTrue(decoded.single().custom)
    }

    @Test
    fun presetsAreValid() {
        assertTrue(Tunings.all.map { it.id }.toSet().size == Tunings.all.size)
        assertEquals(Tunings.default, Tunings.find("std"))
        Instrument.entries.forEach { assertTrue(Tunings.presets(it).isNotEmpty()) }
    }
}
