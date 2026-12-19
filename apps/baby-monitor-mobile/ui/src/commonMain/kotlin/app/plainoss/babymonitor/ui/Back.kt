package app.plainoss.babymonitor.ui

import androidx.compose.runtime.Composable

/** System back (Android back gesture). No-op where the platform has none. */
@Composable
expect fun BackHandlerCompat(enabled: Boolean, onBack: () -> Unit)
