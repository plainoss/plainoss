package app.plainoss.arruler

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A string resource and its already formatted arguments. Logic classes (the AR session) return
 * these so they need no platform context and stay comparable in tests; the UI resolves them when shown.
 */
data class UiText(val resource: StringResource, val args: List<String> = emptyList())

@Composable
fun UiText.resolve(): String =
    if (args.isEmpty()) stringResource(resource) else stringResource(resource, *args.toTypedArray())
