package app.plainoss.suntracker.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo

/** True when the window is wider than tall, which is how Android decides landscape too. */
@Composable
fun isLandscape(): Boolean = LocalWindowInfo.current.containerSize.let { it.width > it.height }
