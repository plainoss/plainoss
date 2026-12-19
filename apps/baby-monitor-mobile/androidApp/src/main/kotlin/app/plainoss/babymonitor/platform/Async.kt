package app.plainoss.babymonitor.platform

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MediaException(message: String) : Exception(message)

private suspend fun sdp(block: (SdpCallback) -> Unit): String = suspendCancellableCoroutine { cont ->
    block(object : SdpCallback {
        override fun onSuccess(sdp: String) { if (cont.isActive) cont.resume(sdp) }
        override fun onError(message: String) { if (cont.isActive) cont.resumeWithException(MediaException(message)) }
    })
}

suspend fun Peer.offer(): String = sdp { createOffer(it) }
suspend fun Peer.answerOffer(remoteOfferSdp: String): String = sdp { answer(remoteOfferSdp, it) }
suspend fun Peer.applyAnswer(remoteAnswerSdp: String) { sdp { acceptAnswer(remoteAnswerSdp, it) } }
suspend fun Peer.currentStats(): PeerStats = suspendCancellableCoroutine { cont -> stats { if (cont.isActive) cont.resume(it) } }
suspend fun Permissions.ask(permission: Permission): Boolean =
    suspendCancellableCoroutine { cont -> request(permission) { if (cont.isActive) cont.resume(it) } }
