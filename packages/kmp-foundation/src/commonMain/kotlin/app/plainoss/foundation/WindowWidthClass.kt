package app.plainoss.foundation

/**
 * Material 3 adaptive window width breakpoints (`< 600 dp`, `600..839 dp`, `>= 840 dp`).
 */
enum class WindowWidthClass {
    Compact,
    Medium,
    Expanded,
}

/**
 * Maps a window width in density-independent pixels ([widthDp]) to its Material 3
 * [WindowWidthClass].
 */
fun windowWidthClassFor(widthDp: Float): WindowWidthClass = when {
    widthDp.isNaN() || widthDp < 600f -> WindowWidthClass.Compact
    widthDp < 840f -> WindowWidthClass.Medium
    else -> WindowWidthClass.Expanded
}

/**
 * Maps an integer window width in density-independent pixels ([widthDp]) to [WindowWidthClass].
 */
fun windowWidthClassFor(widthDp: Int): WindowWidthClass = windowWidthClassFor(widthDp.toFloat())
