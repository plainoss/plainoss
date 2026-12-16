package app.plainoss.arruler.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plainoss.arruler.R
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.platform.LocalRulerPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HistoryPhoto(record: MeasurementRecord, enlarged: Boolean = false) {
    if (!record.hasPhoto) {
        Text(
            stringResource(R.string.history_no_photo),
            color = Muted,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        return
    }
    val store = LocalRulerPlatform.current.store
    var loading by remember(record.id, enlarged) { mutableStateOf(true) }
    val image by produceState<ImageBitmap?>(null, record.id, enlarged) {
        value = withContext(Dispatchers.IO) {
            store.loadPhotoImage(record.id, if (enlarged) 1600 else 480)
        }
        loading = false
    }
    // Reserve explicit aspect-ratio bounds before decode completes so thumbnails never cause CLS.
    val containerModifier = if (enlarged) {
        Modifier.fillMaxWidth().aspectRatio(3f / 4f).heightIn(max = 520.dp)
    } else {
        Modifier.fillMaxWidth().aspectRatio(16f / 10f).heightIn(max = 220.dp)
    }
    Box(
        containerModifier
            .clip(RoundedCornerShape(14.dp))
            .background(Ink.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        val photo = image
        if (photo != null) {
            Image(
                photo,
                stringResource(R.string.history_photo_description, record.label, record.formatted),
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else if (loading) {
            CircularProgressIndicator(Modifier.size(24.dp))
        } else {
            Text(
                stringResource(R.string.history_photo_unavailable),
                color = Muted,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
