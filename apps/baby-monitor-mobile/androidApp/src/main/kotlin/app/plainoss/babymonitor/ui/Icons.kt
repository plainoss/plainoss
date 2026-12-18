package app.plainoss.babymonitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** The app's line icons, drawn from 24×24 SVG paths so no icon library is needed. */
enum class BmIcon(val d: String, val filled: Boolean = false, val autoMirror: Boolean = false) {
    CRIB("M3 5v15M21 5v15M3 16h18M3 9h18M7 9v7M11 9v7M15 9v7M19 9v7"),
    EAR("M6 8.5a6 6 0 1 1 12 0c0 3.5-3 4.5-3 7.5a3 3 0 0 1-5.5 1.6M9 9a3 3 0 0 1 6 0c0 1.5-1.2 2-1.7 3"),
    MIC("M9 6a3 3 0 0 1 6 0v5a3 3 0 0 1-6 0zM5 11a7 7 0 0 0 14 0M12 18v3"),
    BULB("M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z"),
    CAMERA("M5.5 6h7a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3h-7a3 3 0 0 1-3-3V9a3 3 0 0 1 3-3zM15.5 10.5 21 7.5v9l-5.5-3"),
    MOON("M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z"),
    GEAR("M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"),
    CLOSE("M6 6l12 12M18 6 6 18"),
    PLUS("M12 5v14M5 12h14"),
    EXPAND("M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"),
    SHRINK("M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5"),
    CHECK("M5 12.5l4.5 4.5L19 7.5"),
    BACK("M15 5l-7 7 7 7", autoMirror = true),
    BACKSPACE("M21 5H9l-7 7 7 7h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1zM18 9l-6 6M12 9l6 6", autoMirror = true),
    QR("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 14h2v2M14 18h2v2M18 18h2v2"),
    KEYPAD("M5 5h2M11 5h2M17 5h2M5 11h2M11 11h2M17 11h2M5 17h2M11 17h2M17 17h2"),
    PIN("M12 17v5M8 3h8l-1 6 3 4H6l3-4z"),
    BATTERY("M3 8h15a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1zM21 11v2"),
    WIFI_OFF("M2 2l20 20M8.5 16.5a5 5 0 0 1 7 0M5 13a10 10 0 0 1 5.2-2.8M19 13a10 10 0 0 0-2.2-1.6M2 9a15 15 0 0 1 4.2-2.7M22 9a15 15 0 0 0-10-3.9M12 20h.01"),
    CRY("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM8.5 9.5h.01M15.5 9.5h.01M8.5 16.5c2-2 5-2 7 0"),
    BELL("M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.9 1.9 0 0 0 3.4 0"),
    STOP("M7 7h10v10H7z"),
    PAUSE("M9 6v12M15 6v12"),
    BULB_OFF("M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3zM4 4l16 16"),
    SUN("M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"),
    FLIP("M4 9a8 8 0 0 1 14.3-3.6L20 7M20 3v4h-4M20 15a8 8 0 0 1-14.3 3.6L4 17M4 21v-4h4"),
    TORCH("M8 3h8v4l-2 3v11h-4V10L8 7zM12 13v2"),
    SPEAKER("M11 5 6 9H3v6h3l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14", autoMirror = true),
    /** A sound wave: what the nursery hears. */
    WAVE("M4 10v4M8 7v10M12 4v16M16 8v8M20 10.5v3"),
    SPEAKER_OFF("M11 5 6 9H3v6h3l5 4zM16 9l6 6M22 9l-6 6", autoMirror = true),
    BOLT("M13 2L4 14h7l-1 8 9-12h-7z", filled = true),
}

@Composable
fun Icon(icon: BmIcon, color: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val path: Path = remember(icon) { PathParser().parsePathString(icon.d).toPath() }
    val mirror = icon.autoMirror && LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        translate(left = if (mirror) this.size.width else 0f, top = 0f) {
            scale(
                scaleX = if (mirror) -s else s,
                scaleY = s,
                pivot = androidx.compose.ui.geometry.Offset.Zero,
            ) {
                if (icon.filled) drawPath(path, color, style = Fill)
                else drawPath(path, color, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
