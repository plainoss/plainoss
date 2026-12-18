package app.plainoss.babymonitor.signal

import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Frame
import app.plainoss.babymonitor.protocol.Welcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlin.random.Random

/** A WebSocket as the platform provides it (OkHttp on Android). */
interface WsConnection {
    fun send(text: String): Boolean
    fun close(code: Int, reason: String)
}

interface WsListener {
    fun onOpen()
    fun onText(text: String)
    fun onClosed(code: Int, reason: String)
    /**
     * The connection failed or broke. [unpaired]: the server itself refused it with its `unpaired` answer (an unknown
     * room or device), read from its JSON error body, never guessed from a status code or an exception's text.
     * [serverTime]: the server refused the signature's timestamp (this phone's clock is off) and said what time it is.
     */
    fun onFailure(unpaired: Boolean, message: String?, serverTime: Long? = null)
}

fun interface WsFactory {
    fun connect(url: String, listener: WsListener): WsConnection
}

sealed interface ConnState {
    data object Idle : ConnState
    data class Connecting(val attempt: Int) : ConnState
    data class Connected(val welcome: Welcome) : ConnState
    /** Lost (or replaced by a newer connection of this device); retrying after [retryInMs]. */
    data class Waiting(val attempt: Int, val retryInMs: Long, val reason: String) : ConnState
    /** The room or this device no longer exists on the server (it said so twice in a row): pairing must be redone. */
    data object Unpaired : ConnState
}

/**
 * How the link keeps itself honest. The server counts a socket as gone [SERVER_LIVENESS_MS] after its last ping;
 * this phone pings every [pingEveryMs] (three pings in that window) and gives a socket up after [silenceTimeoutMs]
 * without hearing anything (10 s after an unanswered ping), or [probeTimeoutMs] after a network change if the ping
 * it sends then isn't answered: a brief network change recovers in seconds, well before the parent's 30 s alarm.
 */
data class SignalTiming(
    val pingEveryMs: Long = 15_000,
    val silenceTimeoutMs: Long = 25_000,
    val probeTimeoutMs: Long = 5_000,
    /** A connection attempt that hasn't been welcomed by then is given up. */
    val connectTimeoutMs: Long = 20_000,
    val backoffMs: List<Long> = listOf(500, 1_000, 2_000, 4_000, 8_000, 15_000),
    val jitter: Double = 0.2,
) {
    companion object {
        /** The server's liveness window (`LIVENESS_MS`): pings must come more often than this. */
        const val SERVER_LIVENESS_MS = 45_000L
    }
}

/**
 * Keeps one authenticated WebSocket to the room open for as long as it is started: connects, sends heartbeats on a
 * timer (whatever else arrives), detects silent drops, and reconnects with backoff. What arrives (the server's own
 * messages and the sealed envelopes from the other phones) is exposed as one flow, in order, never dropped ([PeerLink]
 * opens the envelopes).
 *
 * [signedUrl] is called for every attempt because each URL carries a fresh timestamp, nonce and signature. [clock]
 * must be monotonic ([app.plainoss.babymonitor.platform.DevicePlatform.elapsedMs]): a wall clock that jumps would
 * look like silence or hide it. A server that says this phone's clock is off hands its time to [onServerTime], and the
 * next attempt goes at once.
 *
 * Replaced (4001) by a newer connection of this device is not the end: the server refuses stale upgrades, so it
 * should not happen, and if it does (a second copy of the app?) this client keeps trying with growing backoff rather
 * than going silent.
 */
class SignalClient(
    private val scope: CoroutineScope,
    private val factory: WsFactory,
    private val signedUrl: suspend () -> String,
    private val clock: () -> Long,
    private val timing: SignalTiming = SignalTiming(),
    private val random: Random = Random.Default,
    private val onServerTime: (Long) -> Unit = {},
) {
    private sealed interface Event {
        data object Open : Event
        data class Text(val text: String) : Event
        data class Closed(val code: Int, val reason: String) : Event
        data class Failure(val unpaired: Boolean, val message: String?, val serverTime: Long?) : Event
    }

    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    /** Suspends (rather than drops) when a collector falls behind: an alert must never be lost to a full buffer. */
    private val _frames = MutableSharedFlow<Frame>(extraBufferCapacity = 256)
    /**
     * Everything that arrives, in order: the server's own messages (welcome, presence, devices, pending) and the
     * other phones' sealed envelopes (unopened).
     */
    val frames: SharedFlow<Frame> = _frames.asSharedFlow()

    private val _pings = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Emits on each periodic heartbeat tick so quiet nursery statuses share the same radio wakeup. */
    val pings: SharedFlow<Unit> = _pings.asSharedFlow()

    private var job: Job? = null
    private var current: WsConnection? = null

    val isConnected: Boolean get() = state.value is ConnState.Connected

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    /** Sends a frame now. Returns false when offline; callers keep their own state and resend on reconnect. */
    fun sendRaw(text: String): Boolean = if (isConnected) current?.send(text) ?: false else false

    fun stop() {
        job?.cancel()
        job = null
        current?.close(1000, "bye")
        current = null
        _state.value = ConnState.Idle
    }

    /**
     * The network changed: waiting to retry, it retries now; connected, the socket must prove itself (a ping answered
     * within [SignalTiming.probeTimeoutMs]) or it is replaced at once; still connecting, it starts over on the new network.
     */
    fun nudge() {
        wake.trySend(Unit)
    }

    private val wake = Channel<Unit>(Channel.CONFLATED)

    private suspend fun run() {
        var attempt = 0
        /** Refusals in a row: one could be a fluke (a proxy, a moment of inconsistency); two mean unpaired. */
        var refusals = 0
        /** Replaced in a row: each waits longer, so two copies of one device can't take turns forever. */
        var replaced = 0
        var skewRetried = false
        while (scope.isActive) {
            _state.value = ConnState.Connecting(attempt)
            val events = Channel<Event>(Channel.UNLIMITED)
            val url = try {
                signedUrl()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val outcome: Outcome = if (url == null) {
                Outcome.Retry("signing failed")
            } else {
                val conn = factory.connect(url, object : WsListener {
                    override fun onOpen() { events.trySend(Event.Open) }
                    override fun onText(text: String) { events.trySend(Event.Text(text)) }
                    override fun onClosed(code: Int, reason: String) { events.trySend(Event.Closed(code, reason)) }
                    override fun onFailure(unpaired: Boolean, message: String?, serverTime: Long?) {
                        events.trySend(Event.Failure(unpaired, message, serverTime))
                    }
                })
                current = conn
                val result = try {
                    session(conn, events) { attempt = 0; refusals = 0; skewRetried = false }
                } finally {
                    conn.close(1000, "reconnect")
                    current = null
                }
                result
            }
            if (outcome is Outcome.Refused && ++refusals >= REFUSALS_FOR_UNPAIRED) {
                _state.value = ConnState.Unpaired
                return
            }
            val wait = when (outcome) {
                Outcome.Refused -> 0L
                Outcome.Replaced -> backoff(maxOf(attempt, REPLACED_FIRST_STEP + replaced++))
                is Outcome.Skewed -> if (skewRetried) backoff(attempt) else 0L.also { skewRetried = true }
                is Outcome.Retry -> {
                    if (outcome.welcomed) replaced = 0
                    if (outcome.immediate) 0L else backoff(attempt)
                }
            }
            _state.value = ConnState.Waiting(attempt, wait, outcome.reason)
            attempt++
            if (wait > 0) {
                select<Unit> {
                    wake.onReceive { }
                    onTimeout(wait) { }
                }
            }
        }
    }

    private fun backoff(attempt: Int): Long {
        val base = timing.backoffMs[minOf(attempt, timing.backoffMs.lastIndex)]
        return (base * (1 + timing.jitter * (random.nextDouble() * 2 - 1))).toLong()
    }

    private sealed interface Outcome {
        val reason: String
        /** The server said this device isn't paired (it closed with 4003 or refused the connection). */
        data object Refused : Outcome { override val reason = "refused" }
        /** A newer connection of this device took over (4001). */
        data object Replaced : Outcome { override val reason = "replaced" }
        /** The server refused this phone's clock; [onServerTime] has its time now. */
        data object Skewed : Outcome { override val reason = "clock skew" }
        /** [immediate]: try again at once (a network change). [welcomed]: the connection had been up. */
        data class Retry(override val reason: String, val immediate: Boolean = false, val welcomed: Boolean = false) : Outcome
    }

    private suspend fun session(conn: WsConnection, events: Channel<Event>, onWelcome: () -> Unit): Outcome {
        val startedAt = clock()
        var open = false
        var welcomed = false
        var lastHeard = startedAt
        var nextPing = Long.MAX_VALUE
        /** A network change asked for proof that this socket still works: an answer must come by then. */
        var probeUntil = Long.MAX_VALUE
        while (true) {
            val now = clock()
            if (!welcomed && now - startedAt >= timing.connectTimeoutMs) return Outcome.Retry("connect timeout")
            if (open) {
                if (now - lastHeard >= timing.silenceTimeoutMs) return Outcome.Retry("heartbeat timeout", welcomed = welcomed)
                if (now >= probeUntil) return Outcome.Retry("no answer after a network change", immediate = true, welcomed = welcomed)
                // On a timer, whatever else arrives: the server's liveness counts pings only.
                if (now >= nextPing) {
                    conn.send(PING)
                    _pings.tryEmit(Unit)
                    nextPing = now + timing.pingEveryMs
                }
            }
            var deadline = if (welcomed) Long.MAX_VALUE else startedAt + timing.connectTimeoutMs
            if (open) deadline = minOf(deadline, lastHeard + timing.silenceTimeoutMs, nextPing, probeUntil)
            val waitFor = (deadline - now).coerceAtLeast(1)
            var woken = false
            val event = select<Event?> {
                events.onReceive { it }
                wake.onReceive { woken = true; null }
                onTimeout(waitFor) { null }
            }
            if (woken) {
                // Still connecting (for a while already): start over on the new network. Connected: prove it works, now.
                if (!open) {
                    if (clock() - startedAt >= timing.probeTimeoutMs) return Outcome.Retry("network changed", immediate = true)
                    continue
                }
                if (probeUntil == Long.MAX_VALUE) {
                    conn.send(PING)
                    val at = clock()
                    nextPing = at + timing.pingEveryMs
                    probeUntil = at + timing.probeTimeoutMs
                }
                continue
            }
            when (event) {
                null -> Unit
                Event.Open -> {
                    open = true
                    lastHeard = clock()
                    nextPing = lastHeard + timing.pingEveryMs
                }
                is Event.Text -> {
                    lastHeard = clock()
                    probeUntil = Long.MAX_VALUE
                    if (event.text == PONG) continue
                    val frame = Codec.decodeFrame(event.text) ?: continue
                    if (frame is Welcome) {
                        welcomed = true
                        onWelcome()
                        _state.value = ConnState.Connected(frame)
                    }
                    _frames.emit(frame)
                }
                is Event.Closed -> return when (event.code) {
                    CLOSE_UNPAIRED -> Outcome.Refused
                    CLOSE_REPLACED -> Outcome.Replaced
                    else -> Outcome.Retry("closed ${event.code}", welcomed = welcomed)
                }
                is Event.Failure -> return when {
                    event.unpaired -> Outcome.Refused
                    event.serverTime != null -> {
                        onServerTime(event.serverTime)
                        Outcome.Skewed
                    }
                    else -> Outcome.Retry(event.message ?: "failure", welcomed = welcomed)
                }
            }
        }
    }

    companion object {
        const val PING = "ping"
        const val PONG = "pong"
        const val CLOSE_REPLACED = 4001
        const val CLOSE_UNPAIRED = 4003
        const val REFUSALS_FOR_UNPAIRED = 2
        /** A replaced connection waits at least this backoff step (about 2 s) before taking over again. */
        const val REPLACED_FIRST_STEP = 2
    }
}
