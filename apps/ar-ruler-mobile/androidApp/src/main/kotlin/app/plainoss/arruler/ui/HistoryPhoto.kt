package app.plainoss.arruler.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.plainoss.arruler.R
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.platform.LocalRulerPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HistoryPhoto(record: MeasurementRecord, enlarged: Boolean = false) {
    val store = LocalRulerPlatform.current.store
    var loading by remember(record.id, enlarged) { mutableStateOf(record.hasPhoto) }
    val image by produceState<ImageBitmap?>(null, record.id, enlarged) {
        if (record.hasPhoto) value = withContext(Dispatchers.IO) {
            store.loadPhotoImage(record.id, if (enlarged) 1600 else 480)
        }
        loading = false
    }
    // Compose owns the loaded image until it leaves the composition; let GC release it after drawing.
    val photo = image
    if (photo != null) {
        Image(
            photo,
            stringResource(R.string.history_photo_description, record.label, record.formatted),
            Modifier.fillMaxWidth().then(if (enlarged) Modifier.heightIn(max = 600.dp) else Modifier.heightIn(max = 220.dp)),
            contentScale = ContentScale.Fit,
        )
    } else if (loading) {
        CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
    } else {
        Text(
            stringResource(if (record.hasPhoto) R.string.history_photo_unavailable else R.string.history_no_photo),
            color = Muted,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
}

@Composable
internal fun HistoryPhotoDialog(record: MeasurementRecord, onShare: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth().padding(12.dp),
            color = Panel,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Text(record.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.history_photo_subtitle, stringResource(record.mode.labelRes), record.formatted),
                    color = Lime,
                )
                HistoryPhoto(record, enlarged = true)
                Row {
                    TextButton(onClick = onShare) { Text(stringResource(R.string.share_photo)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_close_photo)) }
                }
            }
        }
    }
}
