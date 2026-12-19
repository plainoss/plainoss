package app.plainoss.babymonitor.ui

import androidx.compose.runtime.Composable

/** The user asked the system for less motion (Android: animations off; iOS: Reduce Motion). */
@Composable
expect fun reducedMotion(): Boolean
