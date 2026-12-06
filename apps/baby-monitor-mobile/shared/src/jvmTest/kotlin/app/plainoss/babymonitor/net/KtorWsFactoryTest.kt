package app.plainoss.babymonitor.net

import app.plainoss.babymonitor.signal.WsListener
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.path
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The app's WebSocket against a real local server: what was queued before a close always goes out before it (a
 * goodbye and the server's `leave` must not be lost on Stop), and a socket closed during its handshake never stays open.
 */
class KtorWsFactoryTest {
    /** What one server-side session received, then how it ended. */
    private class ServerSide {
        val texts = mutableListOf<String>()
        val ended = CompletableDeferred<Short?>()
    }

    private val sessions = Channel<ServerSide>(Channel.UNLIMITED)
    private lateinit var server: EmbeddedServer<*, *>
    private var port = 0

    @BeforeTest
    fun start() {
        port = java.net.ServerSocket(0).use { it.localPort }
        server = embeddedServer(CIO, port = port, host = "127.0.0.1") {
            install(WebSockets)
            // The slow path holds the handshake, so the app can close while it is still being made.
            intercept(ApplicationCallPipeline.Plugins) { if (context.request.path() == "/slow") delay(500) }
            routing {
                // The Worker's answer to a timestamp off by more than five minutes, to the upgrade and to a plain GET.
                get("/skew") {
                    call.respondText(
                        """{"error":"unauthorized","message":"timestamp outside the allowed clock skew","serverTime":1796247600000}""",
                        ContentType.Application.Json, HttpStatusCode.Unauthorized,
                    )
                }
                for (path in listOf("/ws", "/slow")) webSocket(path) {
                    val side = ServerSide()
                    sessions.send(side)
                    try {
                        for (frame in incoming) if (frame is Frame.Text) side.texts += frame.readText()
                    } finally {
                        side.ended.complete(closeReason.await()?.code)
                    }
                }
            }
        }.start(wait = false)
    }

    @AfterTest
    fun stop() = server.stop(100, 500)

    private class Listener : WsListener {
        val opened = CompletableDeferred<Unit>()
        var openedCount = 0
        override fun onOpen() { openedCount++; opened.complete(Unit) }
        override fun onText(text: String) = Unit
        override fun onClosed(code: Int, reason: String) = Unit
        val failed = CompletableDeferred<Pair<Boolean, Long?>>()
        override fun onFailure(unpaired: Boolean, message: String?, serverTime: Long?) { failed.complete(unpaired to serverTime) }
    }

    @Test
    fun whatWasQueuedBeforeACloseGoesOutBeforeIt() = runBlocking {
        val factory = KtorWsFactory(defaultHttpClient())
        repeat(30) { i ->
            val listener = Listener()
            val conn = factory.connect("ws://127.0.0.1:$port/ws", listener)
            withTimeout(5_000) { listener.opened.await() }
            val side = withTimeout(5_000) { sessions.receive() }
            // As PeerLink.stop does: sealed goodbyes, the server's leave, then close, all at once.
            conn.send("bye-$i")
            conn.send("""{"t":"leave"}""")
            conn.close(1000, "bye")
            assertFalse(conn.send("late"), "nothing goes after the close")
            assertEquals(1000.toShort(), withTimeout(5_000) { side.ended.await() })
            assertEquals(listOf("bye-$i", """{"t":"leave"}"""), side.texts, "round $i")
        }
    }

    @Test
    fun aSocketClosedDuringItsHandshakeNeverStaysOpen() = runBlocking {
        val factory = KtorWsFactory(defaultHttpClient())
        val listener = Listener()
        val conn = factory.connect("ws://127.0.0.1:$port/slow", listener)
        delay(100)
        conn.close(1000, "bye")
        // The handshake is aborted: if the server still gets to open the socket, it ends at once, nobody left reading it.
        val side = withTimeoutOrNull(1_500) { sessions.receive() }
        if (side != null) withTimeout(5_000) { side.ended.await() }
        delay(200)
        assertEquals(0, listener.openedCount, "a closed socket doesn't report opening")
        assertFalse(listener.failed.isCompleted, "nor failing: it was closed on purpose")
    }

    @Test
    fun aRefusedTimestampReportsTheServersTime() = runBlocking {
        val factory = KtorWsFactory(defaultHttpClient())
        val listener = Listener()
        factory.connect("ws://127.0.0.1:$port/skew", listener)
        assertEquals(false to 1_796_247_600_000L, withTimeout(5_000) { listener.failed.await() })
    }

    @Test
    fun aConnectionCutWhileSendingFailsQuietlyInsteadOfCrashing() = runBlocking {
        // A raw server that completes the upgrade, then resets the connection: what airplane mode does mid-send.
        val raw = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val uncaught = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val factory = KtorWsFactory(defaultHttpClient())
            repeat(10) {
                val accepted = Thread {
                    raw.accept().use { sock ->
                        val input = sock.getInputStream().bufferedReader()
                        val key = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }
                            .first { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }.substringAfter(":").trim()
                        val accept = java.util.Base64.getEncoder().encodeToString(
                            java.security.MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
                        )
                        sock.getOutputStream().write(
                            "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray(),
                        )
                        sock.getOutputStream().flush()
                        Thread.sleep(50)
                        sock.setSoLinger(true, 0)
                    }
                }.apply { start() }
                val listener = Listener()
                val ended = CompletableDeferred<Unit>()
                val conn = factory.connect("ws://127.0.0.1:${raw.localPort}/ws", object : WsListener by listener {
                    override fun onClosed(code: Int, reason: String) { ended.complete(Unit) }
                    override fun onFailure(unpaired: Boolean, message: String?, serverTime: Long?) { ended.complete(Unit) }
                })
                // Keep sending through the reset and after it, as the pings do when the network drops.
                withTimeout(5_000) { var i = 0; while (!ended.isCompleted) { conn.send("ping-${i++}"); if (i % 50 == 0) delay(1) } }
                repeat(200) { conn.send("late-$it"); delay(1) }
                accepted.join(5_000)
                conn.close(1000, "bye")
            }
            delay(300)
            assertEquals(emptyList(), uncaught.map { it.toString() }, "a dropped connection never crashes the app")
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
            raw.close()
        }
    }
}
