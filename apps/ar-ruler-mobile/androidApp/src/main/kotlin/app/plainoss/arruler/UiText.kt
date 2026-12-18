package app.plainoss.arruler

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * A string resource and its already formatted arguments. Logic classes (the AR session) return
 * these so they need no platform context and stay comparable in tests; the UI resolves them when shown.
 */
data class UiText(@param:StringRes val resource: Int, val args: List<String> = emptyList())

@Composable
fun UiText.resolve(): String =
    if (args.isEmpty()) stringResource(resource) else stringResource(resource, *args.toTypedArray())
