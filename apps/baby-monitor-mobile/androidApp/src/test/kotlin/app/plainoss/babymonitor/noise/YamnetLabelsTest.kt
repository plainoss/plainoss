package app.plainoss.babymonitor.noise

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YamnetLabelsTest {
    @Test
    fun oneNamePerModelOutputInTheModelsOrder() {
        assertEquals(SoundCategories.CLASSES, YamnetLabels.NAMES.size)
        assertEquals("Speech", YamnetLabels.name(0))
        assertEquals("Crying, sobbing", YamnetLabels.name(SoundCategories.CRYING_SOBBING))
        assertEquals("Baby cry, infant cry", YamnetLabels.name(SoundCategories.BABY_CRY))
        assertEquals("Whistling", YamnetLabels.name(35))
        assertEquals("Music", YamnetLabels.name(132))
        assertEquals("Silence", YamnetLabels.name(494))
        assertEquals("Field recording", YamnetLabels.name(520))
        assertNull(YamnetLabels.name(521), "a newer model's extra class has no name here")
        assertNull(YamnetLabels.name(-1))
    }
}
