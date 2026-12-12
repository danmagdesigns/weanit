package com.example.weanit

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NightShiftTest {
    @Test fun speedsIncreaseEveryThirtySecondsAndStopAtTheMaximum() {
        assertEquals(17f, nightShiftSpeed(0f), .001f)
        assertEquals(17f, nightShiftSpeed(29.99f), .001f)
        assertEquals(24f, nightShiftSpeed(30f), .001f)
        assertEquals(31f, nightShiftSpeed(60f), .001f)
        assertEquals(59f, nightShiftSpeed(180f), .001f)
        assertEquals(59f, nightShiftSpeed(300f), .001f)
    }

    @Test fun steeringChangesOneLaneAndStopsAtTheEdge() {
        val drive = NightDrive(Random(1))
        assertFalse(drive.steer(2))
        assertTrue(drive.steer(1))
        assertFalse(drive.steer(1))
        repeat(20) { drive.update(.016f) }
        assertEquals(2f, drive.playerLane, .001f)
        assertTrue(drive.steer(-1))
        repeat(20) { drive.update(.016f) }
        assertEquals(1f, drive.playerLane, .001f)
    }

    @Test fun roadStaysReadableAheadAndTrafficGrowsAsItApproaches() {
        val road = RoadView(1f)
        val far = road.depthScale(120f)
        val middle = road.depthScale(55f)
        val near = road.depthScale(6f)
        assertTrue(far < middle && middle < near)
        assertTrue(near / far > 5f)
        val farRoadWidth = road.project(3f, 120f).x - road.project(0f, 120f).x
        assertTrue(farRoadWidth > 50f)
        assertTrue(road.project(1.5f, 120f).y > 260f)
    }

    @Test fun trafficInTheSameLaneEndsTheRun() {
        val drive = NightDrive(Random(1))
        drive.traffic += NightTraffic(1, NIGHT_SHIFT_PLAYER_DEPTH + .50f, 0)
        drive.update(.016f)
        assertFalse(drive.crashed)
        drive.update(.016f)
        assertTrue(drive.crashed)
        assertFalse(drive.steer(-1))
    }

    @Test fun lateCleanDodgesBuildTheMultiplier() {
        val drive = NightDrive(Random(1))
        drive.steer(1)
        repeat(9) { drive.update(.016f) }
        drive.traffic += NightTraffic(1, NIGHT_SHIFT_PLAYER_DEPTH + .20f, 0)
        repeat(25) { drive.update(.016f) }
        assertFalse(drive.crashed)
        assertEquals(2, drive.multiplier)
        assertEquals(90, drive.score)
    }
}
