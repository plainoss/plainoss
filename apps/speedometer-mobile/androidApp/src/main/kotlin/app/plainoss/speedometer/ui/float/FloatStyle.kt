package app.plainoss.speedometer.ui.float

import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.FloatShape
import app.plainoss.speedometer.data.FloatSize
import app.plainoss.speedometer.gauge.GaugeMath
import kotlin.math.roundToInt

/** Widget size in dp. Kept compact: Float sits over navigation maps. */
data class FloatDimens(val widthDp: Float, val heightDp: Float)

/** Pure style mapping for the Float widget: sizes, opacity steps and the thin speed bar. */
object FloatStyle {
    /** Opacity slider step (5 %). */
    const val OPACITY_STEP = 0.05f

    fun dimens(shape: FloatShape, size: FloatSize): FloatDimens = when (shape) {
        FloatShape.Pill -> when (size) {
            FloatSize.Small -> FloatDimens(84f, 40f)
            FloatSize.Medium -> FloatDimens(104f, 48f)
            FloatSize.Large -> FloatDimens(128f, 60f)
        }
        FloatShape.Round -> when (size) {
            FloatSize.Small -> FloatDimens(48f, 48f)
            FloatSize.Medium -> FloatDimens(60f, 60f)
            FloatSize.Large -> FloatDimens(76f, 76f)
        }
    }

    /** A slider value snapped to 5 % steps within [AppSettings.MIN_FLOAT_OPACITY]..1. */
    fun opacity(value: Float): Float {
        if (!value.isFinite()) return AppSettings.DEFAULT_FLOAT_OPACITY
        val stepped = (value / OPACITY_STEP).roundToInt() * OPACITY_STEP
        return stepped.coerceIn(AppSettings.MIN_FLOAT_OPACITY, 1f)
    }

    /** Whole percent for the slider label, e.g. 90. */
    fun opacityPercent(value: Float): Int = (opacity(value) * 100).roundToInt()

    /** Number of discrete slider stops between the ends (60 → 100 in 5 % steps = 7). */
    val opacitySteps: Int = ((1f - AppSettings.MIN_FLOAT_OPACITY) / OPACITY_STEP).roundToInt() - 1

    /**
     * The thin bar along the widget: fill toward the limit (amber) and the part past it (red),
     * as fractions of the bar width, plus where the limit mark sits. Same scale as the app's
     * limit bar: 0 to limit / [GaugeMath.LIMIT_MARK_FRACTION]; without an alert the gauge's full scale.
     */
    fun bar(value: Double?, limit: Int?, fullScale: Int, blank: Boolean): BarFractions {
        val range = if (limit != null) limit / GaugeMath.LIMIT_MARK_FRACTION.toDouble() else fullScale.toDouble().coerceAtLeast(1.0)
        val mark = if (limit != null) GaugeMath.LIMIT_MARK_FRACTION else null
        if (blank || value == null) return BarFractions(0f, 0f, mark)
        val fill = (minOf(value, limit?.toDouble() ?: value) / range).toFloat().coerceIn(0f, 1f)
        val over = if (limit == null) 0f else ((value.coerceAtMost(range) - limit) / range).toFloat().coerceAtLeast(0f)
        return BarFractions(fill, over, mark)
    }
}

/** Bar fill up to the limit, the red part past it (starting at [mark]) and the limit mark, all 0..1. */
data class BarFractions(val fill: Float, val over: Float, val mark: Float?)
