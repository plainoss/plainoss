package app.plainoss.babymonitor

import app.plainoss.babymonitor.core.ChaCha20
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.noise.AlertDetector
import app.plainoss.babymonitor.noise.ClassifierScores
import app.plainoss.babymonitor.noise.SoundCategories
import app.plainoss.babymonitor.pairing.Box
import app.plainoss.babymonitor.pairing.BoxKeys
import app.plainoss.babymonitor.pairing.Direction
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.protocol.Alert
import app.plainoss.babymonitor.protocol.AlertEnd
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.Answer
import app.plainoss.babymonitor.protocol.Bye
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.Hangup
import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.Hello
import app.plainoss.babymonitor.protocol.Ice
import app.plainoss.babymonitor.protocol.Offer
import app.plainoss.babymonitor.protocol.ProtocolJson
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.protocol.SettingsMsg
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.session.HowlGuard
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VectorParityTest {
    private fun loadVector(name: String): JSONObject {
        val candidates = listOf(
            File("../../../specs/baby-monitor/vectors/$name"),
            File("../../specs/baby-monitor/vectors/$name"),
            File("../specs/baby-monitor/vectors/$name"),
            File("specs/baby-monitor/vectors/$name"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not find vector $name from cwd=${File(".").absolutePath}")
        return JSONObject(file.readText())
    }

    @Test
    fun cryptoPairingVectors() {
        val json = loadVector("crypto_pairing.json")

        val cc = json.getJSONObject("chacha20")
        val ct = ChaCha20.xor(
            cc.getString("key").fromB64u()!!,
            cc.getString("nonce").fromB64u()!!,
            cc.getString("plaintext").fromB64u()!!,
            cc.getInt("counter"),
        )
        assertEquals(cc.getString("ciphertext"), ct.b64u())

        val p = json.getJSONObject("pairing")
        val roomId = p.getString("roomId")
        val secret = p.getString("secret").fromB64u()!!
        val deviceId = p.getString("deviceId")
        val pub = p.getString("pub")
        val invite = PairingInvite(roomId, secret)
        assertEquals(p.getString("payload"), invite.payload())
        assertEquals(p.getString("link"), invite.link())
        assertEquals(invite, PairingInvite.parse(invite.payload()))
        assertEquals(invite, PairingInvite.parse(invite.link()))
        assertEquals(p.getString("claimToken"), invite.claimToken)
        val pairKey = Pairing.pairKey(roomId, secret)
        assertEquals(p.getString("pairKey"), pairKey.b64u())
        val proof = Pairing.joinProof(pairKey, roomId, deviceId, pub)
        assertEquals(p.getString("joinProof"), proof)
        assertTrue(Pairing.verifyJoinProof(pairKey, roomId, deviceId, pub, proof))
        assertEquals(p.getString("checkNumber"), Pairing.checkNumber(proof))

        val codes = p.getJSONArray("codeNormalization")
        for (i in 0 until codes.length()) {
            val row = codes.getJSONObject(i)
            val norm = Pairing.normaliseCode(row.getString("input"))
            assertEquals(row.getString("normalized"), norm)
            assertEquals(row.getString("formatted"), Pairing.formatCode(norm))
        }

        val b = json.getJSONObject("box")
        val b2p = BoxKeys.derive(b.getString("pairKey").fromB64u()!!, Direction.BABY_TO_PARENT)
        assertEquals(b.getString("encKey"), b2p.enc.b64u())
        assertEquals(b.getString("macKey"), b2p.mac.b64u())
        val p2b = BoxKeys.derive(b.getString("pairKey").fromB64u()!!, Direction.PARENT_TO_BABY)
        assertEquals(b.getString("p2bEncKey"), p2b.enc.b64u())
        assertEquals(b.getString("p2bMacKey"), p2b.mac.b64u())
        val sealed = Box.seal(
            b2p,
            b.getString("type"),
            b.getString("rx").fromB64u()!!,
            b.getString("epoch").fromB64u()!!,
            b.getLong("counter"),
            b.getString("plaintextUtf8").encodeToByteArray(),
        )
        assertEquals(b.getString("sealed"), sealed)
        val parsed = assertNotNull(Box.parse(sealed))
        assertContentEquals(
            b.getString("plaintextUtf8").encodeToByteArray(),
            Box.open(b2p, b.getString("type"), parsed),
        )

        val s = json.getJSONObject("signingStrings")
        val ts = s.getLong("ts")
        val nonce = s.getString("nonce")
        val targetId = s.getString("targetId")
        val targetPub = s.getString("targetPub")
        assertEquals(s.getString("create"), Pairing.createString(roomId, deviceId, ts, nonce, invite.claimToken))
        assertEquals(s.getString("code"), Pairing.codeString(roomId, deviceId, ts, nonce, p.getString("secret")))
        assertEquals(s.getString("join"), Pairing.joinString(roomId, deviceId, ts, nonce, invite.claimToken, proof))
        assertEquals(s.getString("approve"), Pairing.approveString(roomId, deviceId, ts, nonce, targetId, targetPub))
        assertEquals(s.getString("delete"), Pairing.deleteString(roomId, deviceId, ts, nonce, targetId))
        assertEquals(s.getString("devices"), Pairing.devicesString(roomId, deviceId, ts, nonce))
        assertEquals(s.getString("wsListening"), Pairing.wsString(roomId, deviceId, ts, nonce, true))
        assertEquals(s.getString("wsIdle"), Pairing.wsString(roomId, deviceId, ts, nonce, false))
    }

    @Test
    fun alertDetectorVectors() {
        val json = loadVector("alert_detector.json")
        val scenarios = json.getJSONArray("scenarios")
        for (i in 0 until scenarios.length()) {
            val sc = scenarios.getJSONObject(i)
            val detector = AlertDetector(AlertMode.valueOf(sc.getString("mode")))
            val steps = sc.getJSONArray("steps")
            for (j in 0 until steps.length()) {
                val st = steps.getJSONObject(j)
                val ns = st.getJSONArray("newSeconds")
                val arr = FloatArray(ns.length()) { ns.getDouble(it).toFloat() }
                val change = detector.add(
                    st.getDouble("cry").toFloat(),
                    st.getDouble("baby").toFloat(),
                    arr,
                    st.getLong("atMs"),
                )
                val expectedChange = if (st.isNull("expectedChange")) null else AlertDetector.Change.valueOf(st.getString("expectedChange"))
                assertEquals(expectedChange, change, "${sc.getString("name")} step $j change")
                assertEquals(SessionState.valueOf(st.getString("expectedState")), detector.state, "${sc.getString("name")} step $j state")
            }
        }
    }

    @Test
    fun howlGuardVectors() {
        val json = loadVector("howl_detector.json")
        val guard = HowlGuard()
        val steps = json.getJSONArray("guardSteps")
        for (i in 0 until steps.length()) {
            val st = steps.getJSONObject(i)
            val changed = when (st.getString("op")) {
                "onHowl" -> guard.onHowl(st.getLong("nowMs"))
                "tick" -> guard.tick(st.getLong("nowMs"))
                else -> error("Unknown op ${st.getString("op")}")
            }
            assertEquals(st.getBoolean("expectedChanged"), changed, "step $i changed")
            assertTrue(abs(guard.cutDb - st.getDouble("expectedCutDb").toFloat()) < 1e-3f, "step $i cutDb=${guard.cutDb}")
            assertTrue(abs(guard.apply(1f) - st.getDouble("expectedGain").toFloat()) < 1e-4f, "step $i gain=${guard.apply(1f)}")
        }
    }

    @Test
    fun soundCategoriesVectors() {
        val json = loadVector("sound_categories.json")
        assertEquals(json.getInt("classes"), SoundCategories.CLASSES)
        val cases = json.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val raw = FloatArray(SoundCategories.CLASSES)
            val scoresObj = c.getJSONObject("scores")
            scoresObj.keys().forEach { k ->
                raw[k.toInt()] = scoresObj.getDouble(k).toFloat()
            }
            val cs = ClassifierScores(raw)
            assertEquals(Heard.valueOf(c.getString("expectedHeard")), cs.heard, c.getString("name"))
            assertTrue(abs(cs.cry - c.getDouble("expectedCry").toFloat()) < 1e-4f, c.getString("name"))
            assertTrue(abs(cs.baby - c.getDouble("expectedBaby").toFloat()) < 1e-4f, c.getString("name"))
        }
        val rounds = json.getJSONArray("roundScore")
        for (i in 0 until rounds.length()) {
            val r = rounds.getJSONObject(i)
            assertTrue(abs(SoundCategories.roundScore(r.getDouble("input").toFloat()) - r.getDouble("expected").toFloat()) < 1e-4f)
        }
    }

    @Test
    fun protocolMessagesVectors() {
        val json = loadVector("protocol_messages.json")

        val expectedRelayTypes = mapOf(
            "hello" to Codec.typeOf(Hello(rx = "r")),
            "offer" to Codec.typeOf(Offer(sdp = "s", session = "1")),
            "answer" to Codec.typeOf(Answer(sdp = "s", session = "1")),
            "ice" to Codec.typeOf(Ice(session = "1", candidate = "c")),
            "hangup" to Codec.typeOf(Hangup(session = "1")),
            "status" to Codec.typeOf(Status()),
            "alert" to Codec.typeOf(Alert(startedAt = 1L)),
            "alert_end" to Codec.typeOf(AlertEnd(startedAt = 1L, endedAt = 2L)),
            "cmd" to Codec.typeOf(Command(name = Command.VIDEO, on = true)),
            "settings" to Codec.typeOf(SettingsMsg()),
            "bye" to Codec.typeOf(Bye()),
        )
        val validRoles = Role.entries.map {
            ProtocolJson.encodeToJsonElement(Role.serializer(), it).jsonPrimitive.content
        }.toSet()
        val relaySenders = json.getJSONObject("relaySenders")
        val vectorTypes = relaySenders.keys().asSequence().toSet()
        assertEquals(expectedRelayTypes.keys, vectorTypes)
        for ((type, wireType) in expectedRelayTypes) {
            assertEquals(type, wireType)
            val senders = relaySenders.getJSONArray(type)
            assertTrue(senders.length() > 0, "relaySenders[$type] must not be empty")
            for (i in 0 until senders.length()) {
                assertTrue(senders.getString(i) in validRoles, "Invalid role ${senders.getString(i)} for $type")
            }
        }

        // SessionState wire strings match Android Messages.kt exactly.
        val sessionStates = json.getJSONArray("sessionStates")
        val vectorStates = (0 until sessionStates.length()).map { sessionStates.getString(it) }
        val androidStates = SessionState.entries.map {
            ProtocolJson.encodeToJsonElement(Status.serializer(), Status(state = it)).jsonObject["state"]!!.jsonPrimitive.content
        }
        assertEquals(androidStates, vectorStates)

        // Heard wire strings match Android Messages.kt exactly.
        val heardCategories = json.getJSONArray("heardCategories")
        val vectorHeard = (0 until heardCategories.length()).map { heardCategories.getString(it) }
        val androidHeard = Heard.entries.map {
            ProtocolJson.encodeToJsonElement(Heard.serializer(), it).jsonPrimitive.content
        }
        assertEquals(androidHeard, vectorHeard)

        // AlertMode wire strings: intentional delta — vector uses "any" while Android Messages.kt uses "sound".
        val alertModes = json.getJSONArray("alertModes")
        val vectorAlertModes = (0 until alertModes.length()).map { alertModes.getString(it) }
        val androidAlertModes = AlertMode.entries.map {
            ProtocolJson.encodeToJsonElement(AlertMode.serializer(), it).jsonPrimitive.content
        }
        assertEquals(listOf("crying", "baby", "sound"), androidAlertModes)
        assertEquals(listOf("crying", "baby", "any"), vectorAlertModes)
        assertEquals(
            androidAlertModes.map { if (it == "sound") "any" else it },
            vectorAlertModes,
        )

        // Sample statusPayload decodes with ignoreUnknownKeys = true for shared fields.
        // Intentional delta: vector uses heard/nightLight/alertMode/ts while Android Status uses
        // hears/glowLevel/torch/since.
        val samples = json.getJSONObject("samples")
        val statusSample = JSONObject(samples.getJSONObject("statusPayload").toString()).put("t", "status")
        val decodedStatus = assertIs<Status>(Codec.decode(statusSample.toString()))
        assertEquals(SessionState.QUIET, decodedStatus.state)
        assertEquals(84, decodedStatus.battery)
        assertEquals(true, decodedStatus.charging)
        assertEquals(false, decodedStatus.camera)
        assertNull(decodedStatus.hears)

        // Intentional delta: sample alertPayload uses {id, kind, ts}, whereas Android Alert requires
        // {mode, test, level, startedAt}.
        val alertSample = JSONObject(samples.getJSONObject("alertPayload").toString()).put("t", "alert")
        assertNull(Codec.decode(alertSample.toString()))
    }
}
