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

    @Test fun walkingCoinsNeedOneWalkAndHalfAnHourInOneGo() {
        assertEquals(emptySet<String>(), ActivityRecords().walkCoins())
        assertEquals(setOf("first-steps"), ActivityRecords(walks = 3, longestWalkMillis = HALF_HOUR_MILLIS - 1).walkCoins())
        assertEquals(setOf("first-steps", "half-hour-hero"), ActivityRecords(walks = 1, longestWalkMillis = FULL_HOUR_MILLIS - 1).walkCoins())
        assertEquals(setOf("first-steps", "half-hour-hero", "power-hour"), ActivityRecords(walks = 1, longestWalkMillis = FULL_HOUR_MILLIS).walkCoins())
        // The walking coins sit together after First Steps, shortest walk first.
        val order = CoinMilestone.entries.map { it.id }
        assertEquals(order.indexOf("first-steps") + 1, order.indexOf("half-hour-hero"))
        assertEquals(order.indexOf("half-hour-hero") + 1, order.indexOf("power-hour"))
    }

    @Test fun dailyReviewListsEachToolOnceWithItsTotalTime() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val day = 1_766_966_400_000L  // 2025-12-29 00:00 UTC
        fun log(kind: ActivityKind, at: Long, mins: Long, habit: String = "Vaping") =
            ActivityLog(timestamp = day + at, habit = habit, kind = kind, rating = null, millis = mins * 60_000L)
        val logs = listOf(
            log(ActivityKind.WALK, 3_600_000L, 40), log(ActivityKind.WALK, 7_200_000L, 30),
            log(ActivityKind.STRETCH, 9_000_000L, 5), log(ActivityKind.DRAW, 10_000_000L, 12),
            log(ActivityKind.MUSIC, 86_400_000L + 1_000L, 20),       // the next day
            log(ActivityKind.STRETCH, 9_500_000L, 9, habit = "Alcohol")  // another habit
        )
        val used = toolUsage(logs, "2025-12-29", "2025-12-29", setOf("Vaping"), utc).map { it.kind to it.millis }
        assertEquals(listOf(ActivityKind.DRAW, ActivityKind.WALK, ActivityKind.STRETCH), used.map { it.first })
        assertEquals("1 hr 10 mins", toolTimeLabel(used.first { it.first == ActivityKind.WALK }.second))
        assertEquals("5 mins", toolTimeLabel(5 * 60_000L))
        assertEquals("2 hrs", toolTimeLabel(120 * 60_000L))
        assertEquals("1 hr 1 min", toolTimeLabel(61 * 60_000L))
        assertEquals("40 secs", toolTimeLabel(40_000L))
        assertTrue(toolUsage(logs, "2025-12-28", "2025-12-28", setOf("Vaping"), utc).isEmpty())
    }

    @Test fun waterAndGumAddUpOverAWeekInTheChosenUnit() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val monday = 1_766_966_400_000L  // 2025-12-29 00:00 UTC
        val dayMs = 86_400_000L
        fun water(day: Int, ml: Double) = ActivityLog(monday + day * dayMs + 3_600_000L, "Vaping", ActivityKind.WATER, null, 0L, waterMl = ml)
        fun gum(day: Int, n: Int) = ActivityLog(monday + day * dayMs + 3_600_000L, "Vaping", ActivityKind.GUM, null, 0L, gumPieces = n)
        val pint = WaterUnit.PINTS.ml
        val logs = (0..6).map { water(it, pint * 2) } + water(6, pint) + gum(1, 2) + gum(3, 3) +
            water(7, 5000.0)   // the next week
        val week = toolUsage(logs, "2025-12-29", "2026-01-04", setOf("Vaping"), utc)
        assertEquals(listOf(ActivityKind.WATER, ActivityKind.GUM), week.map { it.kind })
        assertEquals("Water · 15 pints", week[0].reportLine(WaterUnit.PINTS, 500))
        assertEquals("Gum · 5 pieces", week[1].reportLine(WaterUnit.PINTS, 500))
        // The same water shown in other units
        assertEquals("8.5 litres", waterLabel(week[0].waterMl, WaterUnit.MILLILITRES, 500))
        assertEquals("750 ml", waterLabel(750.0, WaterUnit.MILLILITRES, 500))
        assertEquals("1 litre", waterLabel(1000.0, WaterUnit.LITRES, 500))
        assertEquals("3 bottles (1.5 litres)", waterLabel(1500.0, WaterUnit.BOTTLES, 500))
        assertEquals("1 glass (250 ml)", waterLabel(250.0, WaterUnit.GLASSES, 500))
        assertEquals("1 pint", waterLabel(pint, WaterUnit.PINTS, 500))
        assertEquals("1 piece", gumLabel(1))
        // Typed amounts: commas work as the decimal point, and nonsense is refused
        assertEquals(1.5, parseAmount("1,5")!!, 1e-9)
        assertNull(parseAmount("0"))
        assertNull(parseAmount(""))
        assertNull(parseAmount("."))
    }

    @Test fun waterHelpChangesWithTheMeasurement() {
        assertTrue(waterUnitHelp(WaterUnit.PINTS, 500).startsWith("If you drank 1 pint of water, type 1"))
        assertTrue(waterUnitHelp(WaterUnit.BOTTLES, 750).contains("750 ml"))
        WaterUnit.entries.forEach { assertTrue(waterUnitHelp(it, 500).contains("amount box below")) }
        assertEquals("0.5", plainNumber(284.1305 / WaterUnit.PINTS.ml))
    }
}
