package app.plainoss.arruler

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * A string resource and its already formatted arguments. Logic classes (the AR controller) return
 * these so they need no Context and stay comparable in tests; the UI resolves them when shown.
 */
data class UiText(@param:StringRes val id: Int, val args: List<String> = emptyList()) {
    fun resolve(resources: Resources): String =
        if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args.toTypedArray())
}

@Composable
fun UiText.resolve(): String =
    if (args.isEmpty()) stringResource(id) else stringResource(id, *args.toTypedArray())
