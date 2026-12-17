package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class PenguinFlingTest {
    @Test fun aimMovesRelativeToTheCurrentAngleAndCanBeFineTuned() {
        assertEquals(44.55f, penguinDragAngle(44.4f, -1f), .0001f)
        assertEquals(44.55f, penguinDragAngle(44.55f, 0f), .0001f)
        assertEquals(44.61f, penguinStepAngle(44.62f, -1), .0001f)
        assertEquals(44.63f, penguinStepAngle(44.62f, 1), .0001f)
        assertEquals(15f, penguinDragAngle(16f, 100f), .0001f)
        assertEquals(75f, penguinStepAngle(75f, 1), .0001f)
    }

    @Test fun optimumIsDerivedFromLaunchHeightAndSpeed() {
        val angle = PenguinTrajectory.bestAngle
        val perfect = PenguinTrajectory(angle, 1f)
        assertTrue(angle in 44.0..45.0)
        assertTrue(perfect.distance in 440.0..460.0)
        assertEquals(0.0, perfect.height(perfect.airtime), .00001)
        assertTrue(perfect.distance > PenguinTrajectory(angle - 2, 1f).distance)
        assertTrue(perfect.distance > PenguinTrajectory(angle + 2, 1f).distance)
        assertTrue(perfect.distance > PenguinTrajectory(angle, .90f).distance)
        assertEquals("99.56m", penguinDistance(9956))
    }

    @Test fun pennyKeepsMovingWhileTurningAtTheApex() {
        val shot = PenguinTrajectory(45.0, 1f)
        val apex = shot.apexSeconds
        val before = shot.flightTimeAt(apex - .2)
        val atPeak = shot.flightTimeAt(apex)
        val after = shot.flightTimeAt(apex + .2)
        assertTrue(before < atPeak && atPeak < after)
        assertTrue(shot.height(atPeak) > shot.height(before))
        assertTrue(shot.height(atPeak) > shot.height(after))
        assertTrue(shot.animatedPitch(apex + .2) > shot.animatedPitch(apex - .2))
        val descent = shot.displayDuration - apex
        assertTrue(shot.animatedPitch(apex + descent * .5) < 45f)
        assertTrue(shot.animatedPitch(apex + descent * .9) in 70f..89f)
        assertEquals(90f, shot.animatedPitch(shot.displayDuration), .0001f)
        val nearGround = shot.flightTimeAt(shot.displayDuration - .25)
        assertTrue(shot.height(nearGround) > 0)
        assertEquals(0.0, shot.height(shot.flightTimeAt(shot.displayDuration)), .00001)
    }

    @Test fun eachBoostTapAddsHalfAMetreAtTheChosenAngle() {
        for (angle in listOf(15.0, 44.62, 75.0)) {
            val normal = PenguinTrajectory(angle, 1f)
            val boosted = PenguinTrajectory(angle, 1f, boostTaps = 15)
            assertEquals(7.5, boosted.boostDistance, .00001)
            assertEquals(normal.distance + 7.5, boosted.distance, .00001)
            assertEquals(normal.airtime, boosted.airtime, .00001)
        }
    }

    @Test fun releasingJustAfterTheFullPowerFrameStillUnlocksBoost() {
        assertTrue(qualifiesForPenguinBoost(1f, null, 1000L))
        assertTrue(qualifiesForPenguinBoost(.89f, 1000L, 1090L))
        assertFalse(qualifiesForPenguinBoost(.89f, 1000L, 1141L))
        assertFalse(qualifiesForPenguinBoost(.99f, null, 1090L))
    }

    @Test fun powerRisesAndFallsWithABriefFullPowerWindow() {
        assertEquals(0f, penguinPower(0f), .001f)
        assertEquals(.5f, penguinPower(.42f), .001f)
        assertEquals(1f, penguinPower(.85f), .001f)
        assertEquals(.5f, penguinPower(1.36f), .001f)
        assertEquals(0f, penguinPower(1.78f), .001f)
    }
}
