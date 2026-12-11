package app.plainoss.babymonitor.media

import org.webrtc.EglBase
import org.webrtc.VideoSink
import org.webrtc.VideoTrack

/**
 * What [app.plainoss.babymonitor.platform.Peer.videoHandle] and `localPreviewHandle()` return on Android, for
 * the VideoView. Sinks are added and removed through the handle, which knows when the track is gone.
 */
abstract class AndroidVideoHandle(val eglContext: EglBase.Context, val mirror: Boolean) {
    abstract fun attach(sink: VideoSink)
    abstract fun detach(sink: VideoSink)
}

/** A remote video track owned by a peer connection; disposed with it. */
class RemoteVideoHandle(eglContext: EglBase.Context, private val track: VideoTrack) : AndroidVideoHandle(eglContext, mirror = false) {
    private val lock = Any()
    private var disposed = false
    private val sinks = mutableSetOf<VideoSink>()

    override fun attach(sink: VideoSink): Unit = synchronized(lock) {
        if (disposed || !sinks.add(sink)) return
        track.addSink(sink)
    }

    override fun detach(sink: VideoSink): Unit = synchronized(lock) {
        if (!sinks.remove(sink) || disposed) return
        track.removeSink(sink)
    }

    /** Called by the peer before it disposes the track. */
    fun dispose(): Unit = synchronized(lock) {
        if (disposed) return
        disposed = true
        sinks.forEach { runCatching { track.removeSink(it) } }
        sinks.clear()
    }
}

/** The nursery camera preview: the camera runs while a view is attached. */
class LocalPreviewHandle(
    eglContext: EglBase.Context,
    private val onAttach: (VideoSink) -> Unit,
    private val onDetach: (VideoSink) -> Unit,
) : AndroidVideoHandle(eglContext, mirror = false) {
    override fun attach(sink: VideoSink) = onAttach(sink)
    override fun detach(sink: VideoSink) = onDetach(sink)
}
