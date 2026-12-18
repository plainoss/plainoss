package app.plainoss.babymonitor.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Native views the shared UI embeds: WebRTC video and the QR camera scanner. */
interface PlatformViews {
    /** Renders the remote video for [handle] (from [app.plainoss.babymonitor.platform.Peer.videoHandle]). */
    @Composable
    fun VideoView(
        handle: Any?,
        modifier: Modifier,
        onZoomChange: ((Float) -> Unit)? = null,
        resetZoomToken: Int = 0,
        targetZoom: Float? = null,
    )

    /** Live camera that reports the text of the first QR code it sees. */
    @Composable
    fun QrScanner(onResult: (String) -> Unit, modifier: Modifier)
}
