package app.plainoss.speedometer.ui.float

import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.FloatShape
import app.plainoss.speedometer.data.FloatSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FloatStyleTest {
    @Test
    fun compactSizes() {
        assertEquals(FloatDimens(84f, 40f), FloatStyle.dimens(FloatShape.Pill, FloatSize.Small))
        assertEquals(FloatDimens(104f, 48f), FloatStyle.dimens(FloatShape.Pill, FloatSize.Medium))
        assertEquals(FloatDimens(128f, 60f), FloatStyle.dimens(FloatShape.Pill, FloatSize.Large))
        assertEquals(FloatDimens(48f, 48f), FloatStyle.dimens(FloatShape.Round, FloatSize.Small))
        assertEquals(FloatDimens(60f, 60f), FloatStyle.dimens(FloatShape.Round, FloatSize.Medium))
        assertEquals(FloatDimens(76f, 76f), FloatStyle.dimens(FloatShape.Round, FloatSize.Large))
    }

    @Test
    fun sizesGrowStrictly() {
        FloatShape.entries.forEach { shape ->
            val widths = FloatSize.entries.map { FloatStyle.dimens(shape, it).widthDp }
            assertEquals(widths.sorted(), widths)
            assertEquals(widths.distinct(), widths)
        }
    }

    @Test
    fun firstLaunchIsMediumAtNinetyPercent() {
        val defaults = AppSettings()
        assertEquals(FloatSize.Medium, defaults.floatSize)
        assertEquals(FloatShape.Pill, defaults.floatShape)
        assertEquals(90, FloatStyle.opacityPercent(defaults.floatOpacity))
    }

    @Test
    fun opacitySnapsToFivePercentWithinRange() {
        assertEquals(0.6f, FloatStyle.opacity(0.1f), 1e-6f)
        assertEquals(1f, FloatStyle.opacity(1.4f), 1e-6f)
        assertEquals(0.75f, FloatStyle.opacity(0.76f), 1e-6f)
        assertEquals(0.8f, FloatStyle.opacity(0.78f), 1e-6f)
        assertEquals(AppSettings.DEFAULT_FLOAT_OPACITY, FloatStyle.opacity(Float.NaN))
        assertEquals(60, FloatStyle.opacityPercent(0.6f))
        assertEquals(100, FloatStyle.opacityPercent(1f))
        // 60, 65, ..., 100 → 9 stops, 7 between the ends.
        assertEquals(7, FloatStyle.opacitySteps)
    }

    @Test
    fun barMatchesTheLimitScale() {
        // Limit 80: the bar spans 0..100, the mark at 0.8.
        val under = FloatStyle.bar(60.0, 80, 120, blank = false)
        assertEquals(0.6f, under.fill, 1e-6f)
        assertEquals(0f, under.over, 1e-6f)
        assertEquals(0.8f, under.mark)

        val over = FloatStyle.bar(90.0, 80, 120, blank = false)
        assertEquals(0.8f, over.fill, 1e-6f)
        assertEquals(0.1f, over.over, 1e-6f)

        val way = FloatStyle.bar(500.0, 80, 120, blank = false)
        assertTrue(way.fill + way.over <= 1f + 1e-6f)
    }

    @Test
    fun barWithoutAlertUsesTheGaugeScale() {
        val b = FloatStyle.bar(60.0, null, 120, blank = false)
        assertEquals(0.5f, b.fill, 1e-6f)
        assertNull(b.mark)
    }

    @Test
    fun staleBarIsEmpty() {
        val b = FloatStyle.bar(60.0, 80, 120, blank = true)
        assertEquals(0f, b.fill)
        assertEquals(0f, b.over)
        assertEquals(0.8f, b.mark)
    }
}
