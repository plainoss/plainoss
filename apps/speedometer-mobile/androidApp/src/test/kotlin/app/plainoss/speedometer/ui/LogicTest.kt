package app.plainoss.speedometer.ui

import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.state.LocationGate
import app.plainoss.speedometer.ui.live.rulerDetent
import kotlin.test.Test
import kotlin.test.assertEquals

class LogicTest {
    @Test
    fun locationGateMapsPermissionAndSwitch() {
        assertEquals(LocationGate.Ready, LocationGate.of(LocationAccess.Precise, asked = true, enabled = true))
        assertEquals(LocationGate.Off, LocationGate.of(LocationAccess.Precise, asked = true, enabled = false))
        assertEquals(LocationGate.Approximate, LocationGate.of(LocationAccess.Approximate, asked = true, enabled = true))
        assertEquals(LocationGate.Ask, LocationGate.of(LocationAccess.None, asked = false, enabled = true))
        assertEquals(LocationGate.Denied, LocationGate.of(LocationAccess.None, asked = true, enabled = true))
    }

    @Test
    fun rulerSettlesOnNearbyFivesOnly() {
        assertEquals(80, rulerDetent(79.0f))
        assertEquals(80, rulerDetent(81.1f))
        assertEquals(78, rulerDetent(77.6f))
        assertEquals(82, rulerDetent(82.4f))
        assertEquals(50, rulerDetent(50.4f))
    }
}
