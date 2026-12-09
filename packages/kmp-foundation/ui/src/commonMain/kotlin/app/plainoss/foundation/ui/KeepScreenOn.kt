package app.plainoss.foundation.ui

import androidx.compose.runtime.Composable

/** Keeps the screen awake while composed with [enabled] true. */
@Composable
expect fun KeepScreenOn(enabled: Boolean = true)
