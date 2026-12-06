package app.plainoss.babymonitor.testkit

import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.pairing.Box
import app.plainoss.babymonitor.pairing.BoxKeys
import app.plainoss.babymonitor.pairing.Direction
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Envelope
import app.plainoss.babymonitor.protocol.Msg
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.CodeState
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.ParentPairing
import app.plainoss.babymonitor.session.ParentPairingFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Two phones and a fake server in one test. */
class Scenario(private val test: TestScope, scope: CoroutineScope = test.backgroundScope) {
    val clock: () -> Long = { test.testScheduler.currentTime + START }
    val hub = MediaHub()
    val server = FakeServer(clock, scope)
    val nurseryPlatform = FakePlatform(clock, hub, "Old Pixel", scope)
    val parentPlatform = FakePlatform(clock, hub, "Anna's iPhone", scope)
    /** Each phone signs with its own clock ([FakeDevice.wallOffsetMs] can put it off). */
    val nurseryBackend = server.backendFor(nurseryPlatform.device::nowMs)
    val parentBackend = server.backendFor(parentPlatform.device::nowMs)
    val nursery = AppController(scope, nurseryPlatform, server.baseUrl, keepCallInBackground = false, ws = server, backend = nurseryBackend)
    val parent = AppController(scope, parentPlatform, server.baseUrl, keepCallInBackground = false, ws = server, backend = parentBackend)

    /** The room of the baby phone the parent paired with last. */
    val room: String get() = parent.store.pairings.parents.last().roomId

    /** Pairs [parent] with [baby] as people do: QR code (or a typed code), then Allow on the baby phone. */
    fun pair(name: String = "Mila", byCode: Boolean = false, baby: AppController = nursery, parent: AppController = this.parent): ParentPairing =
        pairPhones(test.backgroundScope, { test.testScheduler.advanceTimeBy(it); test.testScheduler.runCurrent() }, baby, parent, name, byCode)

    /**
     * What a relayed message (as [FakeServer.relayed] recorded it) says, opened with the pair keys the baby phone
     * holds: tests read the traffic the way only the two phones can.
     */
    fun open(relayed: String): Msg? {
        val env = Codec.decodeFrame(relayed) as? Envelope ?: return null
        val room = nursery.store.pairings.nursery ?: return null
        val fromBaby = env.from == room.myDeviceId
        val parentId = (if (fromBaby) env.to else env.from) ?: return null
        val key = room.parentKeys[parentId]?.key?.fromB64u() ?: return null
        val keys = BoxKeys.derive(key, if (fromBaby) Direction.BABY_TO_PARENT else Direction.PARENT_TO_BABY)
        val plain = Box.open(keys, env.t, Box.parse(env.box) ?: return null) ?: return null
        return Codec.decode(plain.decodeToString(), env.from)
    }

    companion object {
        /** 2026-12-02 21:40 UTC, so night-time formatting is realistic. */
        const val START = 1_796_247_600_000L
    }
}

/**
 * Pairs [parent] with [baby]'s room (made on first use), through the real screens' flows: the baby phone shows its
 * QR code (or, with [byCode], a code), the parent joins and waits, the baby phone allows it. [step] advances the
 * virtual clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun pairPhones(scope: CoroutineScope, step: (Long) -> Unit, baby: AppController, parent: AppController, name: String, byCode: Boolean = false): ParentPairing {
    val flow = baby.nurseryPairing()
    flow.start()
    step(0)
    val ready = flow.state.value as NurseryPairingState.Ready
    val join = if (byCode) {
        flow.showCode()
        step(0)
        val code = ((flow.state.value as NurseryPairingState.Ready).code as CodeState.Shown).code
        scope.async { parent.parentPairing().joinWithCode(code, name) }
    } else {
        scope.async { parent.parentPairing().joinWithScan(ready.invite.link(), name) }
    }
    step(0)
    val request = baby.parentRequests.requests.value.single()
    baby.approveParent(request.id)
    step(0)
    step(ParentPairingFlow.APPROVAL_POLL_MS)
    check(join.isCompleted) { "the parent phone is still waiting" }
    flow.stop()
    baby.refresh()
    parent.refresh()
    return join.getCompleted()
}

object Sounds {
    const val RATE = 16_000

    /** Quiet room: soft noise around −60 dBFS. */
    fun room(ms: Int, seed: Int = 1): ShortArray {
        val r = Random(seed)
        return ShortArray(RATE * ms / 1000) { ((r.nextFloat() * 2 - 1) * 30).toInt().toShort() }
    }

    /** A cry-like sound: 0.9 s voiced bursts around 420 Hz with six harmonics, glide and vibrato, and breaths between. */
    fun cry(ms: Int, gain: Float = 0.3f): ShortArray {
        val n = RATE * ms / 1000
        var phase = 0.0
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val inBurst = t % 1.25
            if (inBurst > 0.9) return@ShortArray ((Random.nextFloat() * 2 - 1) * 30).toInt().toShort()
            val f0 = 420 + 60 * sin(PI * inBurst / 0.9) + 8 * sin(2 * PI * 6 * t)
            phase += 2 * PI * f0 / RATE
            var v = 0.0
            for (h in 1..6) v += sin(h * phase) / h
            val env = minOf(1.0, inBurst / 0.03, (0.9 - inBurst) / 0.03)
            (v * env * gain * 32767 / 2).toInt().coerceIn(-32767, 32767).toShort()
        }
    }
}
