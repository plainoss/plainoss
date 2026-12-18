package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.sky.CameraPose
import kotlin.test.Test
import kotlin.test.assertEquals

class SunGuidanceTest {
    @Test
    fun arrowToTheRightSitsOnTheRightEdge() {
        val a = SunGuidance.edgeArrow(1000.0, 2000.0, margin = 50.0, angleDegrees = 90.0)
        assertEquals(950.0, a.x, 1e-9)
        assertEquals(1000.0, a.y, 1e-9)
        assertEquals(Turn.Right, a.turn)
    }

    @Test
    fun arrowUpSitsOnTheTopEdge() {
        val a = SunGuidance.edgeArrow(1000.0, 2000.0, margin = 50.0, angleDegrees = 0.0)
        assertEquals(500.0, a.x, 1e-9)
        assertEquals(50.0, a.y, 1e-9)
        assertEquals(Turn.Up, a.turn)
    }

    @Test
    fun diagonalArrowHitsTheNearerEdge() {
        assertEquals(1000.0, SunGuidance.edgeArrow(1000.0, 1000.0, 0.0, 45.0).x, 1e-9)
        assertEquals(0.0, SunGuidance.edgeArrow(1000.0, 1000.0, 0.0, 45.0).y, 1e-9)
        // On a tall screen a 45° ray reaches the side first.
        val tall = SunGuidance.edgeArrow(1000.0, 2000.0, 0.0, 135.0)
        assertEquals(1000.0, tall.x, 1e-9)
        assertEquals(1500.0, tall.y, 1e-9)
    }

    @Test
    fun turnFollowsTheArrowQuarter() {
        assertEquals(Turn.Down, SunGuidance.turnFor(180.0))
        assertEquals(Turn.Left, SunGuidance.turnFor(270.0))
        assertEquals(Turn.Up, SunGuidance.turnFor(350.0))
        assertEquals(Turn.Up, SunGuidance.turnFor(-20.0))
    }

    @Test
    fun describesTheSunRelativeToTheCamera() {
        val pose = CameraPose.fromHeadingPitch(90.0, 0.0)
        assertEquals(
            RelativeSun(HorizontalRelative.Right, VerticalRelative.Up, 40, 12),
            SunGuidance.describe(pose, 130.0, 12.0),
        )
        assertEquals(
            RelativeSun(HorizontalRelative.Left, VerticalRelative.Down, 40, 5),
            SunGuidance.describe(pose, 50.0, -5.0),
        )
    }

    @Test
    fun namesTheShorterTurnAcrossNorth() {
        val pose = CameraPose.fromHeadingPitch(10.0, 30.0)
        assertEquals(
            RelativeSun(HorizontalRelative.Left, VerticalRelative.Level, 20, 1),
            SunGuidance.describe(pose, 350.0, 31.0),
        )
    }

    @Test
    fun describesStraightAheadAndBehind() {
        val pose = CameraPose.fromHeadingPitch(200.0, 0.0)
        assertEquals(
            RelativeSun(HorizontalRelative.Ahead, VerticalRelative.Up, 1, 20),
            SunGuidance.describe(pose, 201.0, 20.0),
        )
        assertEquals(
            RelativeSun(HorizontalRelative.Behind, VerticalRelative.Up, 180, 20),
            SunGuidance.describe(pose, 20.0, 20.0),
        )
    }
}
