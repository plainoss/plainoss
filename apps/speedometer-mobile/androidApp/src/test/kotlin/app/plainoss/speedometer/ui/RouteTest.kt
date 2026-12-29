package app.plainoss.speedometer.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteTest {
    @Test
    fun routesRoundTripThroughTheirKeys() {
        for (route in listOf(Route.History, Route.Settings, Route.Trip("1733050000000"))) {
            assertEquals(route, Route.parse(route.key))
        }
    }

    @Test
    fun unknownOrUnsafeKeysAreDropped() {
        assertNull(Route.parse("live"))
        assertNull(Route.parse("trip:"))
        assertNull(Route.parse("trip:../secrets"))
    }
}
