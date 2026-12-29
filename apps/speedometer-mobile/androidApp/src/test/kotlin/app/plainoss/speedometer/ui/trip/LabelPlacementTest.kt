package app.plainoss.speedometer.ui.trip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LabelPlacementTest {
    private val plot = LabelRect(0f, 0f, 300f, 100f)
    private val w = 50f
    private val h = 12f

    private fun place(lineY: Float, ink: List<InkColumn>, avoid: List<LabelRect> = emptyList()) =
        LabelPlacement.limitLabel(lineY, w, h, plot, gap = 2f, margin = 2f, ink = ink, avoid = avoid)

    /** A flat line at [y] (thin band) across the whole plot. */
    private fun flat(y: Float, from: Float = 0f, to: Float = 300f) = listOf(InkColumn(from, y - 1, y + 1), InkColumn(to, y - 1, y + 1))

    @Test
    fun rightAlignedAboveTheLineWhenFree() {
        val spot = place(lineY = 50f, ink = flat(80f))
        assertTrue(spot.clear)
        assertEquals(LabelRect(250f, 36f, 300f, 48f), spot.rect)
    }

    @Test
    fun movesLeftWhenTheLineCrossesAtTheRight() {
        // Speed sits right on the label's default spot near the end of the trip.
        val ink = flat(80f, 0f, 200f) + listOf(InkColumn(210f, 40f, 44f), InkColumn(300f, 40f, 44f))
        val spot = place(lineY = 50f, ink = ink)
        assertTrue(spot.clear)
        assertTrue(spot.rect.top < 50f, "still above the line")
        assertTrue(spot.rect.right <= 210f - 2f, "left of the crossing: ${spot.rect}")
    }

    @Test
    fun goesBelowWhenTheWholeStripAboveIsInk() {
        val spot = place(lineY = 50f, ink = flat(42f))
        assertTrue(spot.clear)
        assertEquals(52f, spot.rect.top)
    }

    @Test
    fun interpolatesBetweenSparsePoints() {
        // Two far-apart points; the straight segment between them passes the default spot.
        val ink = listOf(InkColumn(0f, 100f, 100f), InkColumn(300f, 40f, 40f))
        val default = LabelRect(250f, 36f, 300f, 48f)
        assertTrue(LabelPlacement.inkCost(default, ink) > 0f)
        assertTrue(place(lineY = 50f, ink = ink).clear)
    }

    @Test
    fun avoidsOtherLabels() {
        val maxLabel = LabelRect(240f, 30f, 300f, 46f)
        val spot = place(lineY = 50f, ink = flat(80f), avoid = listOf(maxLabel))
        assertTrue(spot.clear)
        assertFalse(spot.rect.inflate(2f).overlaps(maxLabel))
    }

    @Test
    fun noFreeSpotAsksForAChip() {
        // A noisy band fills the plot from top to bottom.
        val ink = (0..30).map { InkColumn(it * 10f, 0f, 100f) }
        assertFalse(place(lineY = 50f, ink = ink).clear)
    }

    @Test
    fun lineAtTheTopStillFitsBelow() {
        val spot = place(lineY = 2f, ink = flat(80f))
        assertTrue(spot.clear)
        assertTrue(spot.rect.top >= 2f)
    }
}
