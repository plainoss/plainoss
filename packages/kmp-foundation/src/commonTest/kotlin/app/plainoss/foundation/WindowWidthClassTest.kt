package app.plainoss.foundation

import kotlin.test.Test
import kotlin.test.assertEquals

class WindowWidthClassTest {
    @Test
    fun compactBelow600Dp() {
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(0))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(390))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(599))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(599.99f))
    }

    @Test
    fun mediumFrom600To839Dp() {
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(600))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(600f))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(720))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(839))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(839.99f))
    }

    @Test
    fun expandedFrom840DpAndAbove() {
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(840))
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(840f))
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(1032))
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(Float.POSITIVE_INFINITY))
    }

    @Test
    fun nonPositiveAndNaNWidthsDefaultToCompact() {
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(-1))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(-42.5f))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(Float.NEGATIVE_INFINITY))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(Float.NaN))
    }
}
