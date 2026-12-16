package app.plainoss.babymonitor.net

import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.randomId
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.protocol.ApproveRequest
import app.plainoss.babymonitor.protocol.ClaimCodeRequest
import app.plainoss.babymonitor.protocol.ClaimCodeResponse
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.CodeRequest
import app.plainoss.babymonitor.protocol.CodeResponse
import app.plainoss.babymonitor.protocol.CreateRoomRequest
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.DevicesResponse
import app.plainoss.babymonitor.protocol.ExpiresResponse
import app.plainoss.babymonitor.protocol.JoinRequest
import app.plainoss.babymonitor.protocol.PendingDevice
import app.plainoss.babymonitor.protocol.ProtocolJson
import app.plainoss.babymonitor.protocol.PushTokenRequest
import app.plainoss.babymonitor.signal.WsConnection
import app.plainoss.babymonitor.signal.WsFactory
import app.plainoss.babymonitor.signal.WsListener
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer

/**
 * A server answer that wasn't a success. [code] is the protocol error code from its JSON body (`expired`…).
 * [serverTime]: the server refused the request's timestamp (this phone's clock is off) and said what time it is.
 */
class ApiException(val status: Int, val code: String, message: String, val serverTime: Long? = null) : Exception(message) {
    /** The server's own answer for an unknown room or device (or a signature it can't check): not paired. */
    val unpaired: Boolean get() = status == 401 && code == "unpaired"
}

/**
 * The time this phone signs requests with: its own clock, corrected by how far off the server said it is. The server
 * refuses timestamps more than five minutes off (a phone with a wrong clock would otherwise never connect); its
 * refusal carries its time, which this learns, and the request goes again.
 */
class ServerClock(private val local: () -> Long) {
    @kotlin.concurrent.Volatile private var offset = 0L

    fun now(): Long = local() + offset

    fun learn(serverTime: Long) {
        offset = serverTime - local()
    }
}

expect fun platformHttpClient(): HttpClient

fun defaultHttpClient(): HttpClient = platformHttpClient().config {
    install(WebSockets) { pingIntervalMillis = 0 }
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 20_000
        socketTimeoutMillis = 60_000
    }
    expectSuccess = false
}

/** The signalling server as the app uses it. [SignalApi] talks HTTP; tests use an in-memory fake. */
interface SignalBackend {
    val baseUrl: String
    /** Opens (or restarts) the invite for [claimToken], creating the room first if needed. Returns when it expires. */
    suspend fun openInvite(roomId: String, key: DeviceKey, deviceId: String, name: String, claimToken: String): Long
    /** A 6-digit code for an open invite: the server learns [PairingInvite.secret]. */
    suspend fun code(invite: PairingInvite, key: DeviceKey, deviceId: String): CodeResponse
    suspend fun claimCode(code: String): PairingInvite
    /** Uses the invite to ask to join. The phone then waits for the baby phone's approval until the returned time. */
    suspend fun join(invite: PairingInvite, key: DeviceKey, deviceId: String, name: String, proof: String): Long
    /** Baby phone: admits a waiting parent phone. */
    suspend fun approve(roomId: String, key: DeviceKey, deviceId: String, target: PendingDevice)
    /** Removes a device (or a waiting one); one that is already gone counts as removed. */
    suspend fun removeDevice(roomId: String, key: DeviceKey, signerId: String, targetId: String)
    /** The room's devices, read without connecting (so it never touches this device's session socket). */
    suspend fun devices(roomId: String, key: DeviceKey, deviceId: String): DevicesResponse
    /** Registers or updates this parent phone's APNs push token for background alerts in [roomId]. */
    suspend fun registerPushToken(roomId: String, key: DeviceKey, deviceId: String, token: String, sandbox: Boolean, armed: Boolean) {}
    /** Removes this parent phone's APNs push token from [roomId]. */
    suspend fun unregisterPushToken(roomId: String, key: DeviceKey, deviceId: String) {}
    /**
     * A signed WebSocket URL. [listening]: the socket of a running session (the baby phone listening, a parent
     * monitoring); any other (pairing, a one-off stop) makes this phone count as connected but not listening.
     */
    fun wsUrl(roomId: String, key: DeviceKey, deviceId: String, listening: Boolean): String
    /** The server refused a timestamp and said what time it is: sign with that from now on. */
    fun learnServerTime(serverTime: Long)
}

/**
 * HTTP side of the signalling server. All calls are signed with the device key and carry a one-off nonce; see the
 * protocol doc.
 */
class SignalApi(
    override val baseUrl: String,
    private val client: HttpClient,
    private val clock: ServerClock,
) : SignalBackend {
    /**
     * Runs a signed request with the server's time; if the server says the clock is off, once more with its time.
     * Each run signs anew (a new timestamp and nonce).
     */
    private suspend fun <T> signed(request: suspend (ts: Long) -> T): T = try {
        request(clock.now())
    } catch (e: ApiException) {
        val serverTime = e.serverTime ?: throw e
        clock.learn(serverTime)
        request(clock.now())
    }

    override fun learnServerTime(serverTime: Long) = clock.learn(serverTime)

    override suspend fun openInvite(roomId: String, key: DeviceKey, deviceId: String, name: String, claimToken: String): Long = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.createString(roomId, deviceId, ts, nonce, claimToken))
        val text = post("/v1/rooms", CreateRoomRequest(roomId, DeviceInfo(deviceId, key.publicKey, name), claimToken, ts, nonce, sig), CreateRoomRequest.serializer())
        ProtocolJson.decodeFromString(ExpiresResponse.serializer(), text).expiresAt
    }

    override suspend fun code(invite: PairingInvite, key: DeviceKey, deviceId: String): CodeResponse = signed { ts ->
        val nonce = randomId()
        val secret = invite.secret.b64u()
        val sig = key.sign(Pairing.codeString(invite.roomId, deviceId, ts, nonce, secret))
        val text = post("/v1/codes", CodeRequest(invite.roomId, deviceId, secret, ts, nonce, sig), CodeRequest.serializer())
        ProtocolJson.decodeFromString(CodeResponse.serializer(), text)
    }

    override suspend fun claimCode(code: String): PairingInvite {
        val text = post("/v1/codes/claim", ClaimCodeRequest(code), ClaimCodeRequest.serializer())
        val r = ProtocolJson.decodeFromString(ClaimCodeResponse.serializer(), text)
        return PairingInvite.parse("${PairingInvite.PREFIX}${r.roomId}.${r.secret}") ?: throw ApiException(200, "bad_response", "Malformed code response")
    }

    override suspend fun join(invite: PairingInvite, key: DeviceKey, deviceId: String, name: String, proof: String): Long = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.joinString(invite.roomId, deviceId, ts, nonce, invite.claimToken, proof))
        val text = post(
            "/v1/rooms/${invite.roomId}/join",
            JoinRequest(invite.claimToken, DeviceInfo(deviceId, key.publicKey, name), proof, ts, nonce, sig),
            JoinRequest.serializer(),
        )
        ProtocolJson.decodeFromString(ExpiresResponse.serializer(), text).expiresAt
    }

    override suspend fun approve(roomId: String, key: DeviceKey, deviceId: String, target: PendingDevice): Unit = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.approveString(roomId, deviceId, ts, nonce, target.id, target.pub))
        post("/v1/rooms/$roomId/devices/${target.id}/approve", ApproveRequest(deviceId, target.pub, ts, nonce, sig), ApproveRequest.serializer())
        Unit
    }

    override suspend fun removeDevice(roomId: String, key: DeviceKey, signerId: String, targetId: String): Unit = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.deleteString(roomId, signerId, ts, nonce, targetId))
        val response = client.delete("$baseUrl/v1/rooms/$roomId/devices/$targetId") { signedHeaders(signerId, ts, nonce, sig) }
        if (response.status.isSuccess() || response.status.value == 404) return@signed
        val error = response.toError()
        if (!error.unpaired) throw error
    }

    override suspend fun devices(roomId: String, key: DeviceKey, deviceId: String): DevicesResponse = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.devicesString(roomId, deviceId, ts, nonce))
        val response = client.get("$baseUrl/v1/rooms/$roomId/devices") { signedHeaders(deviceId, ts, nonce, sig) }
        if (!response.status.isSuccess()) throw response.toError()
        ProtocolJson.decodeFromString(DevicesResponse.serializer(), response.bodyAsText())
    }

    override suspend fun registerPushToken(
        roomId: String,
        key: DeviceKey,
        deviceId: String,
        token: String,
        sandbox: Boolean,
        armed: Boolean,
    ): Unit = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.pushRegisterString(roomId, deviceId, ts, nonce, token, sandbox, armed))
        val response = client.put("$baseUrl/v1/rooms/$roomId/devices/$deviceId/push") {
            contentType(ContentType.Application.Json)
            setBody(ProtocolJson.encodeToString(PushTokenRequest.serializer(), PushTokenRequest(token, sandbox, armed, ts, nonce, sig)))
        }
        if (!response.status.isSuccess()) throw response.toError()
    }

    override suspend fun unregisterPushToken(roomId: String, key: DeviceKey, deviceId: String): Unit = signed { ts ->
        val nonce = randomId()
        val sig = key.sign(Pairing.pushDeleteString(roomId, deviceId, ts, nonce))
        val response = client.delete("$baseUrl/v1/rooms/$roomId/devices/$deviceId/push") {
            signedHeaders(deviceId, ts, nonce, sig)
        }
        if (response.status.isSuccess() || response.status.value == 404) return@signed
        val error = response.toError()
        if (!error.unpaired) throw error
    }

    private fun io.ktor.client.request.HttpRequestBuilder.signedHeaders(deviceId: String, ts: Long, nonce: String, sig: String) {
        header("x-bm-device", deviceId)
        header("x-bm-ts", ts.toString())
        header("x-bm-nonce", nonce)
        header("x-bm-sig", sig)
    }

    /** A freshly signed WebSocket URL; each connection attempt needs a new one. */
    override fun wsUrl(roomId: String, key: DeviceKey, deviceId: String, listening: Boolean): String {
        val ts = clock.now()
        val nonce = randomId()
        val sig = key.sign(Pairing.wsString(roomId, deviceId, ts, nonce, listening))
        val ws = baseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        val l = if (listening) 1 else 0
        return "$ws/v1/rooms/$roomId/ws?device=${deviceId.encodeURLParameter()}&ts=$ts&nonce=$nonce&sig=$sig&listening=$l"
    }

    private suspend fun <T> post(path: String, body: T, serializer: KSerializer<T>): String {
        val response = client.post("$baseUrl$path") {
            contentType(ContentType.Application.Json)
            setBody(ProtocolJson.encodeToString(serializer, body))
        }
        if (!response.status.isSuccess()) throw response.toError()
        return response.bodyAsText()
    }
}

/** The server's error from its JSON body; without one (a proxy, a captive portal) only the status is known. */
private suspend fun HttpResponse.toError(): ApiException {
    val text = runCatching { bodyAsText() }.getOrDefault("")
    val e = Codec.decodeError(text)
    return ApiException(status.value, e?.error ?: "http_${status.value}", e?.message ?: text.take(200), e?.serverTime)
}

/**
 * WebSockets through Ktor, for [app.plainoss.babymonitor.signal.SignalClient].
 *
 * One coroutine owns each socket from handshake to end, so a [WsConnection.close] can never lose what was queued
 * before it (a goodbye, the server's `leave`). A close during the handshake cancels it: the request is aborted, and
 * an upgrade that still completes is torn down at once instead of staying open with nobody reading it (the server
 * also refuses an upgrade signed before the device's live socket, should one arrive late).
 */
class KtorWsFactory(private val client: HttpClient) : WsFactory {
    override fun connect(url: String, listener: WsListener): WsConnection = KtorWs(url, listener).also { it.start() }

    private inner class KtorWs(private val url: String, private val listener: WsListener) : WsConnection {
        /**
         * The writer and closer run beside the session, not in it, so a socket error in them (the network drops
         * mid-send) would otherwise skip the catch below and crash the process. They catch their own; this is the
         * last guard, and the reader reports the failure either way.
         */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })
        private val queued = Channel<String>(Channel.UNLIMITED)
        /** Completed once by [close]: the close frame to send after everything queued before it. */
        private val closeRequest = CompletableDeferred<CloseReason>()
        /** Completed when the handshake succeeded; until then a close aborts it. */
        private val opened = CompletableDeferred<Unit>()

        fun start() {
            scope.launch {
                val owner = this
                try {
                    client.webSocket(url) {
                        val s = this
                        opened.complete(Unit)
                        // Queued frames first, then (once asked) the close frame: in this order, whatever the threads do.
                        val writer = owner.launch {
                            // A dead socket ends the writing; the reader below sees it and reports the failure.
                            try {
                                for (text in queued) s.outgoing.send(Frame.Text(text))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                        owner.launch {
                            val reason = closeRequest.await()
                            // The close frame after the queue, then the server's answer: only then is it torn down.
                            withTimeoutOrNull(CLOSE_TIMEOUT_MS) {
                                writer.join()
                                runCatching { s.close(reason) }
                                runCatching { s.closeReason.await() }
                            }
                            scope.cancel()
                        }
                        if (!closeRequest.isCompleted) listener.onOpen()
                        for (frame in s.incoming) if (frame is Frame.Text && !closeRequest.isCompleted) listener.onText(frame.readText())
                        val reason = s.closeReason.await()
                        if (!closeRequest.isCompleted) listener.onClosed(reason?.code?.toInt() ?: 1006, reason?.message ?: "")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!closeRequest.isCompleted) {
                        if (opened.isCompleted) listener.onFailure(false, e.message)
                        else refusal(url).let { listener.onFailure(it.unpaired, e.message, it.serverTime) }
                    }
                } finally {
                    // The server ended it (or it failed): nothing more to send. After our own close, the closer cancels.
                    if (!closeRequest.isCompleted) scope.cancel()
                }
            }
        }

        override fun send(text: String): Boolean = !closeRequest.isCompleted && queued.trySend(text).isSuccess

        override fun close(code: Int, reason: String) {
            if (!closeRequest.complete(CloseReason(code.toShort(), reason))) return
            queued.close()
            // Still in its handshake: abort it rather than let the upgrade complete behind this phone's back.
            if (!opened.isCompleted) scope.cancel()
        }
    }

    private class Refusal(val unpaired: Boolean, val serverTime: Long?)

    /**
     * Engines don't reliably say why an upgrade was refused. Asking the same URL over plain HTTP (the server checks the
     * clock, then the room, device and signature before the upgrade, and uses no nonce for a plain GET) tells "not
     * paired" (its own JSON answer) and "your clock is off" (with its time) apart from anything else, which is retried.
     */
    private suspend fun refusal(wsUrl: String): Refusal = try {
        val httpUrl = wsUrl.replaceFirst("wss://", "https://").replaceFirst("ws://", "http://")
        val response = client.get(httpUrl)
        val error = Codec.decodeError(response.bodyAsText())
        Refusal(
            unpaired = response.status.value == 401 && error?.error == "unpaired",
            serverTime = error?.serverTime?.takeIf { response.status.value == 401 && error.error == "unauthorized" },
        )
    } catch (_: Exception) {
        Refusal(false, null)
    }

    private companion object {
        /** A close that can't get through (no network) gives up after this long. */
        const val CLOSE_TIMEOUT_MS = 5_000L
    }
}
