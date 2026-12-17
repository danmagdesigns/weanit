package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class ActivityToolsTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val red = 0xFFFF0000.toInt()

    @Test fun bucketFillsTheAreaButStopsAtLines() {
        // 5x3 white picture with a black wall down the middle column.
        val w = 5
        val pixels = IntArray(w * 3) { if (it % w == 2) black else white }
        assertTrue(floodFill(pixels, w, 3, 0, 0, red))
        for (row in 0 until 3) {
            assertEquals(red, pixels[row * w + 0])
            assertEquals(red, pixels[row * w + 1])
            assertEquals(black, pixels[row * w + 2])
            assertEquals(white, pixels[row * w + 3])
        }
    }

    @Test fun bucketReachesSoftEdgesButNotOtherColours() {
        val nearlyWhite = 0xFFF0F0F0.toInt()
        val pixels = intArrayOf(white, nearlyWhite, black)
        floodFill(pixels, 3, 1, 0, 0, red)
        assertArrayEquals(intArrayOf(red, red, black), pixels)
    }

    @Test fun bucketOnTheSameColourChangesNothing() {
        val pixels = IntArray(4) { red }
        assertFalse(floodFill(pixels, 2, 2, 1, 1, red))
        assertFalse(floodFill(pixels, 2, 2, 5, 5, white))
    }

    @Test fun gpsWobbleIsIgnoredButRealWalkingCounts() {
        val start = GpsFix(51.5000, -0.1000, 5f, 0)
        // About 2 metres away: GPS wobble, not walking.
        assertEquals(0.0, WalkDistance.step(start, GpsFix(51.50002, -0.1000, 5f, 2_000))!!, 0.0)
        // About 11 metres in 10 seconds: a walk.
        val walked = WalkDistance.step(start, GpsFix(51.5001, -0.1000, 5f, 10_000))!!
        assertEquals(11.1, walked, 0.5)
    }

    @Test fun gpsJumpsAndPoorReadingsAreSkipped() {
        val start = GpsFix(51.5000, -0.1000, 5f, 0)
        // 111 metres in 2 seconds is far faster than walking.
        assertNull(WalkDistance.step(start, GpsFix(51.5010, -0.1000, 5f, 2_000)))
        assertNull(WalkDistance.step(start, GpsFix(51.5001, -0.1000, 60f, 10_000)))
    }

    @Test fun distanceLabelsSuitShortAndLongWalks() {
        assertEquals("850 m", distanceLabel(850.0, DistanceUnit.KILOMETRES))
        assertEquals("2.34 km", distanceLabel(2340.0, DistanceUnit.KILOMETRES))
        assertEquals("1.00 mi", distanceLabel(1609.344, DistanceUnit.MILES))
        assertEquals("12.4 mi", distanceLabel(12.4 * 1609.344, DistanceUnit.MILES))
        assertEquals(DistanceUnit.MILES, defaultDistanceUnit("gb"))
        assertEquals(DistanceUnit.KILOMETRES, defaultDistanceUnit("FR"))
    }

    @Test fun treadmillDistanceComesFromSteps() {
        val walk = WalkState(active = true, treadmill = true, steps = 1000, stepLengthCm = 75)
        assertEquals(750.0, walk.distanceMetres, 0.001)
        assertEquals(750.0, stepDistanceMetres(1000, 75), 0.001)
    }

    @Test fun outdoorDistanceKeepsStepsWalkedBeforeGpsFoundThePhone() {
        val waiting = WalkState(active = true, steps = 200, stepLengthCm = 75)
        assertEquals(150.0, waiting.distanceMetres, 0.001)
        val found = waiting.copy(hasGpsFix = true, metresBeforeFix = 150.0, gpsMetres = 500.0, steps = 900)
        assertEquals(650.0, found.distanceMetres, 0.001)
    }

    @Test fun pausedTimeDoesNotCount() {
        val running = WalkState(active = true, accumulatedMillis = 60_000, resumedAtElapsed = 1_000)
        assertEquals(90_000, running.elapsed(31_000))
        assertEquals(60_000, running.copy(paused = true).elapsed(31_000))
    }

    @Test fun walkClockAndPace() {
        assertEquals("5:07", clockLabel(307_000))
        assertEquals("1:02:05", clockLabel(3_725_000))
        assertEquals("12:00 /km", walkPace(12 * 60_000L, 1000.0, DistanceUnit.KILOMETRES))
        assertNull(walkPace(60_000, 10.0, DistanceUnit.KILOMETRES))
    }

    @Test fun recordsComeFromTheLogs() {
        val logs = listOf(
            ActivityLog(1, "Pouches", ActivityKind.WALK, 4, 600_000, distanceMetres = 1200.0, steps = 1500),
            ActivityLog(2, "Pouches", ActivityKind.WALK, null, 900_000, distanceMetres = 800.0, steps = 1800, treadmill = true),
            ActivityLog(3, "Pouches", ActivityKind.STRETCH, 3, 300_000, stretches = 4),
            ActivityLog(4, "Pouches", ActivityKind.DRAW, 5, 420_000)
        )
        val records = activityRecords(logs)
        assertEquals(2, records.walks)
        assertEquals(1200.0, records.furthestWalkMetres, 0.0)
        assertEquals(900_000, records.longestWalkMillis)
        assertEquals(1800, records.mostSteps)
        assertEquals(2000.0, records.totalWalkMetres, 0.0)
        assertEquals(4, records.totalStretches)
        assertEquals(420_000, records.totalDrawingMillis)
    }

    @Test fun everyStretchHasStepsAndASensibleHold() {
        assertTrue(STRETCHES.size >= 10)
        STRETCHES.forEach {
            assertTrue(it.name, it.steps.isNotEmpty())
            assertTrue(it.name, it.holdSeconds in 10..60)
        }
    }
}
