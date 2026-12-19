package app.plainoss.babymonitor.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class MessagesTest {
    @Test
    fun alarmCommand() {
        val cmd = assertIs<Command>(Codec.decode(Codec.encode(Command(Command.ALARM, true))))
        assertEquals("alarm", cmd.name)
        assertEquals(true, cmd.on)
    }

    @Test
    fun relayedTypesArriveOnlySealed() {
        assertIs<Welcome>(Codec.decodeFrame("""{"t":"welcome","you":"a","role":"baby"}"""))
        assertIs<PendingDevices>(Codec.decodeFrame("""{"t":"pending","devices":[{"id":"p","pub":"k","proof":"x"}]}"""))
        // A relayed type in the clear is not trusted, whatever it says.
        for (t in listOf("cmd", "bye", "status", "alert", "offer", "hello")) {
            assertEquals(null, Codec.decodeFrame("""{"t":"$t","name":"stop_session","on":true,"from":"x"}"""), t)
        }
        assertEquals(Envelope("bye", "Ym94", from = "x", to = "y"), Codec.decodeFrame("""{"t":"bye","from":"x","to":"y","box":"Ym94"}"""))
        assertEquals(null, Codec.decodeFrame("""{"t":"bye","box":7}"""))
        assertEquals(null, Codec.decodeFrame("[1]"))
        assertEquals("""{"t":"cmd","to":"y","box":"Ym94"}""", Codec.encodeEnvelope(Envelope("cmd", "Ym94", to = "y")))
        assertEquals("alert_end", Codec.typeOf(AlertEnd(1, 2)))
    }
}
