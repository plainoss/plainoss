package app.plainoss.suntracker.ui.components

internal object TimeRibbonMath {
    const val MAX_TICKS = 48

    fun millisPerPx(widthPx: Float, visibleHours: Float, hourMillis: Long): Float =
        if (widthPx > 1f) visibleHours * hourMillis / widthPx else 0f
}
