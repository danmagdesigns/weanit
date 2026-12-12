package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class WeanyWormTest {
    @Test fun firstCompletedScoreCelebratesEvenWhenZero() {
        assertTrue(isGameRecord(0, null))
        assertTrue(isGameRecord(1, 0))
        assertFalse(isGameRecord(0, 0))
        assertFalse(isGameRecord(4, 4))
        assertTrue(isGameRecord(5, 4))
    }

    @Test fun eatingMovesOneCellAndAddsExactlyOneSegment() {
        val garden = WormGarden(initialFood = WormCell(9, 10))
        assertEquals(WormStep.ATE, garden.step())
        assertEquals(WormCell(9, 10), garden.body.first())
        assertEquals(4, garden.body.size)
        assertEquals(1, garden.foodEaten)
        assertEquals(2, garden.score)
        assertFalse(garden.food in garden.body)
    }

    @Test fun eachSpeedAwardsItsOwnPointsWithoutChangingGrowth() {
        for ((index, speed) in WormSpeed.entries.withIndex()) {
            val garden = WormGarden(initialFood = WormCell(9, 10), speed = speed)
            assertEquals(WormStep.ATE, garden.step())
            assertEquals(index + 1, garden.score)
            assertEquals(4, garden.body.size)
        }
        assertTrue(WormSpeed.SLOW.stepMillis > WormSpeed.MEDIUM.stepMillis)
        assertEquals(220L, WormSpeed.MEDIUM.stepMillis)
        assertTrue(WormSpeed.FAST.stepMillis < WormSpeed.MEDIUM.stepMillis)
    }

    @Test fun movingIntoWallOrBodyEndsTheRun() {
        val wall = WormGarden(initialBody = listOf(WormCell(19, 3)), initialFood = WormCell(1, 1))
        assertEquals(WormStep.CRASHED, wall.step())
        val body = WormGarden(
            initialBody = listOf(WormCell(3, 3), WormCell(3, 4), WormCell(4, 4), WormCell(4, 3), WormCell(4, 2)),
            initialFood = WormCell(1, 1)
        )
        assertEquals(WormStep.CRASHED, body.step())
    }

    @Test fun bufferedTurnsApplyOnSeparateTicksAndRejectReversals() {
        val garden = WormGarden(initialFood = WormCell(1, 1))
        assertFalse(garden.turn(WormDirection.LEFT))
        assertTrue(garden.turn(WormDirection.UP))
        assertTrue(garden.turn(WormDirection.LEFT))
        assertEquals(WormStep.MOVED, garden.step())
        assertEquals(WormCell(8, 9), garden.body.first())
        assertEquals(WormStep.MOVED, garden.step())
        assertEquals(WormCell(7, 9), garden.body.first())
        assertEquals(3, garden.body.size)
    }
}
