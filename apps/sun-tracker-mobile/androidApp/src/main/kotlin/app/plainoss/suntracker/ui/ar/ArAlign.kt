package app.plainoss.suntracker.ui.ar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlin.math.abs

/** Crosshair in the middle of the view, the point that gets lined up with the real sun. */
@Composable
fun AlignCrosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = 22.dp.toPx()
        val gap = 8.dp.toPx()
        val stroke = 2.dp.toPx()
        listOf(Color.Black.copy(alpha = 0.5f) to stroke * 2.2f, Color.White to stroke).forEach { (color, width) ->
            drawCircle(color, r, c, style = Stroke(width))
            drawLine(color, Offset(c.x - r - gap, c.y), Offset(c.x - gap, c.y), width)
            drawLine(color, Offset(c.x + gap, c.y), Offset(c.x + r + gap, c.y), width)
            drawLine(color, Offset(c.x, c.y - r - gap), Offset(c.x, c.y - gap), width)
            drawLine(color, Offset(c.x, c.y + gap), Offset(c.x, c.y + r + gap), width)
        }
    }
}

/**
 * Instructions and actions while aligning. [sunUp] is false when the real sun is below the
 * horizon right now, so there is nothing to aim at.
 */
@Composable
fun AlignPanel(
    sunUp: Boolean,
    currentOffset: Double,
    onSet: () -> Unit,
    onReset: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = HudBackground,
        contentColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.widthIn(max = 460.dp).testTag("ar_align_panel"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (sunUp) {
                    "Point the crosshair at the real sun, then tap Set. Don't look straight at the sun."
                } else {
                    "Aligning needs the real sun in the sky. Try again in daylight."
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (abs(currentOffset) >= 0.5) {
                Text(
                    "Current correction ${signedDegrees(currentOffset)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel", color = Color.White) }
                if (abs(currentOffset) >= 0.5) {
                    TextButton(onClick = onReset, modifier = Modifier.heightIn(min = 48.dp).testTag("ar_align_reset")) {
                        Text("Reset", color = Color.White)
                    }
                }
                Button(
                    onClick = onSet,
                    enabled = sunUp,
                    colors = ButtonDefaults.buttonColors(containerColor = PhaseColors.Sun, contentColor = Color(0xFF2A1A00)),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ar_align_set"),
                ) { Text("Set") }
            }
        }
    }
}

/** "+12°" / "−7°". */
internal fun signedDegrees(degrees: Double): String = (if (degrees < 0) "−" else "+") + Format.degrees(abs(degrees), 0)
