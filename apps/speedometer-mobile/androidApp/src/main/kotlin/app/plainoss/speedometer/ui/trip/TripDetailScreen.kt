package app.plainoss.speedometer.ui.trip

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberWindowWidthClass
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.SpeedTheme

const val TRIP_DETAIL_TAG = "trip_detail"
const val DETAIL_DELETE_TAG = "detail_delete"

/**
 * A saved trip from history: the same chart and stats as the summary, with Delete (asks
 * once, inline). [trips] is the loaded history (null while loading); when the trip is gone
 * a short note says so.
 */
@Composable
fun TripDetailScreen(
    id: String,
    trips: List<StoredTrip>?,
    unit: SpeedUnit,
    onRefresh: () -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val text = rememberTripText(format)
    val reduced = rememberReducedMotion()
    val widthClass = rememberWindowWidthClass()
    val maxContentWidth = if (widthClass == WindowWidthClass.Compact) Dp.Unspecified else 680.dp
    // After process death the history is not loaded yet.
    LaunchedEffect(Unit) { if (trips == null) onRefresh() }
    val trip = trips?.firstOrNull { it.id == id }
    var confirm by rememberSaveable(id) { mutableStateOf(false) }
    BackHandler(enabled = confirm) { confirm = false }
    ScreenScaffold(
        title = stringResource(R.string.summary_title),
        subtitle = trip?.let { text.span(it.summary) },
        onBack = onBack,
        modifier = Modifier.testTag(TRIP_DETAIL_TAG),
    ) {
        if (trip == null) {
            if (trips != null) Text(stringResource(R.string.trip_not_found), color = colors.muted, fontSize = 15.sp, modifier = Modifier.padding(18.dp))
            return@ScreenScaffold
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = maxContentWidth).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TripReport(trip.summary, unit)
                AnimatedContent(
                    targetState = confirm,
                    transitionSpec = {
                        if (reduced) EnterTransition.None togetherWith ExitTransition.None
                        else (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith fadeOut()
                    },
                    label = "detail-actions",
                    modifier = Modifier.padding(top = 8.dp),
                ) { confirming ->
                    if (confirming) {
                        ConfirmCard(
                            title = stringResource(R.string.summary_delete_title),
                            confirmLabel = stringResource(R.string.summary_delete),
                            onKeep = { confirm = false },
                            onConfirm = {
                                onDelete(trip.id)
                                onBack()
                            },
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TripButton(stringResource(R.string.summary_delete), { confirm = true }, TripButtonKind.Tonal, Modifier.weight(1f).testTag(DETAIL_DELETE_TAG))
                            TripButton(stringResource(R.string.action_done), onBack, TripButtonKind.Primary, Modifier.weight(1f))
                        }
                    }
                }
                OnDeviceNote(Modifier.padding(top = 10.dp))
            }
        }
    }
}
