package app.plainoss.speedometer.ui.trip

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.action_done
import app.plainoss.speedometer.resources.summary_delete
import app.plainoss.speedometer.resources.summary_delete_title
import app.plainoss.speedometer.resources.summary_discard
import app.plainoss.speedometer.resources.summary_discard_title
import app.plainoss.speedometer.resources.summary_history_off
import app.plainoss.speedometer.resources.summary_save
import app.plainoss.speedometer.resources.summary_saved
import app.plainoss.speedometer.resources.summary_title
import app.plainoss.speedometer.resources.summary_title_new
import app.plainoss.speedometer.resources.summary_trivial_body
import app.plainoss.speedometer.resources.summary_trivial_title
import app.plainoss.speedometer.resources.trip_date_time
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.ui.components.BackHandler
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

const val TRIP_SUMMARY_TAG = "trip_summary"
const val SUMMARY_SAVE_TAG = "summary_save"
const val SUMMARY_DISCARD_TAG = "summary_discard"
const val SUMMARY_DONE_TAG = "summary_done"
const val SUMMARY_TRIVIAL_TAG = "summary_trivial"

/**
 * After a trip: the speed chart, distance, duration, moving time, average, max and altitude,
 * then Save or Discard. Discard asks once, inline. A very short trip suggests Discard
 * (it becomes the primary button). A trip that was already saved (ended from the
 * notification) offers Done and Delete; with trip history off there is only Done.
 * Back keeps the trip when history is on, like leaving with Save.
 */
@Composable
fun TripSummaryScreen(
    finished: FinishedTrip,
    unit: SpeedUnit,
    saveHistory: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDone: () -> Unit,
) {
    val format = rememberSpeedFormat()
    val text = rememberTripText(format)
    val trip = finished.summary
    val saved = finished.savedId != null
    var confirm by rememberSaveable { mutableStateOf(false) }
    val back = when {
        confirm -> ({ confirm = false })
        saved || !saveHistory -> onDone
        else -> onSave
    }
    BackHandler(onBack = back)
    val subtitle = text.span(trip).let { if (saved) stringResource(Res.string.trip_date_time, it, stringResource(Res.string.summary_saved)) else it }
    ScreenScaffold(
        title = stringResource(if (saved) Res.string.summary_title else Res.string.summary_title_new),
        onBack = back,
        modifier = Modifier.testTag(TRIP_SUMMARY_TAG),
        subtitle = subtitle,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val suggestDiscard = !saved && saveHistory && trip.isTrivial
            if (suggestDiscard) TrivialHint()
            TripReport(trip, unit)
            AnimatedContent(
                targetState = confirm,
                transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith fadeOut() },
                label = "summary-actions",
                modifier = Modifier.padding(top = 8.dp),
            ) { confirming ->
                if (confirming) {
                    ConfirmCard(
                        title = stringResource(if (saved) Res.string.summary_delete_title else Res.string.summary_discard_title),
                        confirmLabel = stringResource(if (saved) Res.string.summary_delete else Res.string.summary_discard),
                        onKeep = { confirm = false },
                        onConfirm = onDiscard,
                    )
                } else {
                    SummaryActions(saved, saveHistory, suggestDiscard, onSave, onDone, onAskDiscard = { confirm = true })
                }
            }
            if (saveHistory || saved) OnDeviceNote(Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun SummaryActions(
    saved: Boolean,
    saveHistory: Boolean,
    suggestDiscard: Boolean,
    onSave: () -> Unit,
    onDone: () -> Unit,
    onAskDiscard: () -> Unit,
) {
    val colors = SpeedTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            saved -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TripButton(stringResource(Res.string.summary_delete), onAskDiscard, TripButtonKind.Tonal, Modifier.weight(1f).testTag(SUMMARY_DISCARD_TAG))
                TripButton(stringResource(Res.string.action_done), onDone, TripButtonKind.Primary, Modifier.weight(1f).testTag(SUMMARY_DONE_TAG))
            }
            !saveHistory -> {
                Text(stringResource(Res.string.summary_history_off), color = colors.muted, fontSize = 14.sp)
                TripButton(stringResource(Res.string.action_done), onDone, TripButtonKind.Primary, Modifier.fillMaxWidth().testTag(SUMMARY_DONE_TAG))
            }
            suggestDiscard -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TripButton(stringResource(Res.string.summary_save), onSave, TripButtonKind.Tonal, Modifier.weight(1f).testTag(SUMMARY_SAVE_TAG))
                TripButton(stringResource(Res.string.summary_discard), onAskDiscard, TripButtonKind.Primary, Modifier.weight(1f).testTag(SUMMARY_DISCARD_TAG))
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TripButton(stringResource(Res.string.summary_discard), onAskDiscard, TripButtonKind.Tonal, Modifier.weight(1f).testTag(SUMMARY_DISCARD_TAG))
                TripButton(stringResource(Res.string.summary_save), onSave, TripButtonKind.Primary, Modifier.weight(1f).testTag(SUMMARY_SAVE_TAG))
            }
        }
    }
}

@Composable
private fun TrivialHint() {
    val colors = SpeedTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(SUMMARY_TRIVIAL_TAG)
            .background(colors.amber.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(stringResource(Res.string.summary_trivial_title), style = LabelStyle.copy(fontSize = 15.sp), color = colors.amber)
        Text(stringResource(Res.string.summary_trivial_body), color = colors.ink.copy(alpha = 0.85f), fontSize = 13.sp)
    }
}
