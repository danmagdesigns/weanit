package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class TrackerTest {
    private val date = "2026-11-21"
    private val base = Day(date, cap = 4, spacing = 120, bedtime = 22 * 60, first = 8 * 60)

    @Test fun pouchPlanUsesOvernightBedtimeAndTracksProductWhenTimesAreEdited() {
        val firstProduct = PouchProduct("ZYN", 6.0, 10)
        val secondProduct = PouchProduct("VELO", 4.0, 20)
        val day = base.copy(cap = 5, spacing = 180, bedtime = 26 * 60, first = 13 * 60,
            pouches = PouchCheckIn(listOf(firstProduct, secondProduct), emptyList())).plan()
        assertEquals(listOf(13, 16, 19, 22, 25).map { it * 60 }, day.slots.map { it.minute })

        val logged = day.log(13 * 60, index = 0, product = firstProduct)
            .log(16 * 60, index = 0, product = secondProduct)
            .editActual(0, 17 * 60, from = 17 * 60)
        val checkIn = requireNotNull(logged.pouches)
        assertEquals(listOf(secondProduct, firstProduct), checkIn.used)
        assertEquals(9, checkIn.remaining(firstProduct))
        assertEquals(19, checkIn.carryForward().products[1].openingStock)
    }

    @Test fun lateFirstUseStillGetsATimeForEveryUseInTheCapPastBedtime() {
        val day = base.plan().log(minute = 19 * 60, from = 19 * 60)
        assertEquals(listOf(19 * 60), day.actual)
        assertEquals(listOf(21, 23, 25).map { it * 60 }, day.slots.map { it.minute })
    }

    @Test fun movedSlotRecalculatesFlexibleTimesWithoutLoggingUse() {
        val day = base.plan().move(0, 9 * 60, from = 8 * 60)
        assertTrue(day.actual.isEmpty())
        assertEquals(SlotType.LOCKED, day.slots.first().type)
        assertEquals(listOf(9, 11, 13, 15).map { it * 60 }, day.slots.map { it.minute })
    }

    @Test fun skippedSlotStaysSkippedAfterLogging() {
        val skipped = base.plan().skip(1, from = 8 * 60)
        val logged = skipped.log(9 * 60, index = 0, from = 9 * 60)
        assertEquals(listOf(9 * 60), logged.actual)
        assertEquals(listOf(Slot(10 * 60, SlotType.SKIPPED), Slot(12 * 60), Slot(14 * 60)), logged.slots)
    }

    @Test fun reopenRetainsLogAndPlanAndCanFinishAgain() {
        val open = base.plan().log(8 * 60).skip(0)
        val finished = open.finish()
        assertEquals(1, finished.count)
        assertEquals(finished, finished.log(12 * 60))
        assertEquals(open, finished.reopen())
        assertEquals(2, finished.reopen().log(12 * 60).finish().count)
    }

    @Test fun addingAnOvernightPouchKeepsTheOriginalDayFinished() {
        val original = PouchProduct("ZYN", 6.0, 10)
        val late = PouchProduct("VELO", 4.0, 20)
        val finished = base.copy(
            actual = listOf(22 * 60),
            slots = listOf(Slot(23 * 60, SlotType.SKIPPED)),
            pouches = PouchCheckIn(listOf(original, late), listOf(original), craving = 4)
        ).finish()
        val amended = finished.addToFinishedDay(24 * 60 + 15, late)
        assertEquals(finished.date, amended.date)
        assertEquals(DayStatus.FINISHED, amended.status)
        assertEquals(finished.slots, amended.slots)
        assertEquals(listOf(22 * 60, 24 * 60 + 15), amended.actual)
        val checkIn = requireNotNull(amended.pouches)
        assertEquals(listOf(original, late), checkIn.used)
        assertEquals(19, checkIn.remaining(late))
        assertEquals(4, checkIn.craving)
        assertEquals(2, amended.count)
    }

    @Test fun deletingEntriesPreservesFinishedStatusAndUpdatesTotals() {
        val first = PouchProduct("First", 6.0, 10)
        val second = PouchProduct("Second", 4.0, 20)
        val logged = base.finish().copy(
            actual = listOf(600, 600),
            pouches = PouchCheckIn(listOf(first, second), listOf(first, second))
        )
        val amended = logged.deleteEntry(Habit.POUCHES, 0)
        assertEquals(DayStatus.FINISHED, amended.status)
        assertEquals(listOf(600), amended.actual)
        assertEquals(listOf(second), amended.pouches?.used)
        assertEquals(10, amended.pouches?.remaining(first))

        val drinks = base.finish().copy(drinks = listOf(DrinkLog("Wine", 1200, 2.0), DrinkLog("Beer", 1300, 1.5)))
        assertEquals(1.5, drinks.deleteEntry(Habit.ALCOHOL, 0).usageTotal)

        val vaping = base.finish().copy(vaping = VapeDay(entries = listOf(
            VapeEntry(600, puffs = 5), VapeEntry(900, puffs = 10)
        )))
        val remaining = vaping.deleteEntry(Habit.VAPING, 1)
        assertEquals(1, remaining.vaping?.sessions)
        assertEquals(5L, remaining.vaping?.puffs)

        for (habit in listOf(Habit.CIGARETTES, Habit.WEED)) {
            assertEquals(listOf(900), base.finish().copy(actual = listOf(600, 900)).deleteEntry(habit, 0).actual)
        }
    }

    @Test fun gameTimeIsAssignedToLocalCalendarDays() {
        val zone = java.util.TimeZone.getTimeZone("Europe/London")
        val end = java.util.Calendar.getInstance(zone).apply {
            clear()
            set(2026, java.util.Calendar.JULY, 5, 0, 2)
        }.timeInMillis
        assertEquals(mapOf("2026-07-04" to 480_000L, "2026-07-05" to 120_000L),
            playTimeByDate(end, 600_000L, zone))
        assertEquals(mapOf("2026-07-05" to 120_000L), playTimeByDate(end, 120_000L, zone))
        assertTrue(playTimeByDate(end, 0L, zone).isEmpty())
    }

    @Test fun unknownDayBreaksStreakAndZeroCountExtendsIt() {
        val tracker = Tracker().withDay(base.finish())
            .withDay(base.copy(date = shiftDate(date, -1), status = DayStatus.UNLOGGED))
        assertEquals(1, tracker.streak(date))
        assertEquals(1, tracker.streak(shiftDate(date, 1)))
        assertEquals(0, tracker.streak(shiftDate(date, 2)))
    }

    @Test fun catchUpIncludesDaysAfterSetupAndStopsWhenUpToDate() {
        val profile = Profile("", "Sample", 4.0, 5, 480, 1320, Goal.QUIT, "", 0.25, date)
        val tracker = Tracker(profile)
        val next = shiftDate(date, 1)
        assertNull(tracker.pendingDay(date))
        assertEquals(date, tracker.pendingDay(next))
        assertEquals(date, tracker.withDay(base).pendingDay(next))
        assertNull(tracker.withDay(base.copy(status = DayStatus.UNLOGGED)).pendingDay(next))
        assertEquals(date, tracker.withDay(base.copy(date = next).finish()).pendingDay(shiftDate(next, 1)))
    }

    @Test fun gradualQuitAdjustsCapAfterRecordedDays() {
        val target = shiftDate(date, 7)
        val profile = Profile("", "Sample", 4.0, 5, 480, 1320, Goal.QUIT, target, 0.25, date)
        val tracker = (0..2).fold(Tracker(profile)) { state, offset ->
            state.withDay(base.copy(date = shiftDate(date, offset)).finish())
        }
        assertEquals(4, tracker.suggestedCap(date))
        assertEquals(3, tracker.suggestedCap(shiftDate(date, 3)))
        assertEquals(0, tracker.suggestedCap(target))
    }

    @Test fun manualPlanKeepsOtherTimesAndAllowsRecordingAboveCap() {
        val manual = base.copy(cap = 2, manual = true).plan(listOf(Slot(680), Slot(840)))
        assertEquals(listOf(Slot(840)), manual.log(720, index = 0).slots)
        val logged = manual.log(720, index = 0).log(950).log(1050)
        assertEquals(3, logged.count)
        assertTrue(logged.slots.isEmpty())
    }

    @Test fun lateBedtimeSuggestsTimesAfterMidnightForTobaccoAndWeed() {
        val late = base.copy(cap = 5, spacing = 120, bedtime = 25 * 60, first = 18 * 60).plan()
        assertEquals(listOf(18, 20, 22, 24, 26).map { it * 60 }, late.slots.map { it.minute })
        val logged = late.log(24 * 60 + 30, from = 24 * 60 + 30)
        assertEquals(listOf(24 * 60 + 30), logged.actual)
    }

    @Test fun everyUseInTheCapGetsATimeEvenPastBedtimeAndMidnight() {
        val day = base.copy(cap = 7, spacing = 120, bedtime = 22 * 60 + 30, first = 14 * 60).plan()
        assertEquals(listOf(14, 16, 18, 20, 22, 24, 26).map { it * 60 }, day.slots.map { it.minute })
        val pouch = day.copy(pouches = PouchCheckIn(listOf(PouchProduct("ZYN", 6.0)), emptyList())).plan()
        assertEquals(7, pouch.slots.size)
    }

    @Test fun openDayCarriesOverPastMidnightAndBedtimeUntilFinished() {
        val today = "2026-11-22"
        val open = Tracker(days = mapOf(date to base.copy(bedtime = 22 * 60 + 30)))
        assertEquals(date, open.carriedOverDay(today))
        assertNull(open.copy(days = open.days + (date to base.finish())).carriedOverDay(today))
        assertNull(open.copy(days = open.days + (today to base.copy(date = today))).carriedOverDay(today))
        assertNull(Tracker().carriedOverDay(today))
        assertNull(open.carriedOverDay(shiftDate(today, 1)))
    }

    @Test fun timesEnteredWhileYesterdayIsOpenLandOnTheRightSideOfMidnight() {
        val now = 100 // 01:40
        assertEquals(1440 + 80, carriedOverMinute(80, now))
        assertEquals(1440 + 100, carriedOverMinute(100, now))
        assertEquals(23 * 60 + 50, carriedOverMinute(23 * 60 + 50, now))
    }

    @Test fun missedDayChoicesSaveClearOutcomes() {
        val logged = base.copy(actual = listOf(600, 700))
        assertEquals(4, logged.resolveMissed(Habit.CIGARETTES, MissedDayChoice.ROUGH_TOTAL, 4.0)?.count)
        assertEquals(DayStatus.ROUGH, logged.resolveMissed(Habit.CIGARETTES, MissedDayChoice.ROUGH_TOTAL, 4.0)?.status)
        assertNull(logged.resolveMissed(Habit.CIGARETTES, MissedDayChoice.ROUGH_TOTAL, 1.0))
        assertNull(logged.resolveMissed(Habit.CIGARETTES, MissedDayChoice.NONE))
        assertEquals(2, logged.resolveMissed(Habit.CIGARETTES, MissedDayChoice.AS_LOGGED)?.count)
        assertNull(logged.resolveMissed(Habit.CIGARETTES, MissedDayChoice.UNKNOWN)?.count)
        val none = requireNotNull(base.resolveMissed(Habit.WEED, MissedDayChoice.NONE))
        assertEquals(0.0, requireNotNull(none.usageTotal), 0.0)
        val drinks = base.copy(drinks = listOf(DrinkLog("Pint", 1200, 2.3)))
        assertEquals(5.0, requireNotNull(drinks.resolveMissed(Habit.ALCOHOL, MissedDayChoice.ROUGH_TOTAL, 5.0)?.usageTotal), 1e-9)
        assertNull(drinks.resolveMissed(Habit.ALCOHOL, MissedDayChoice.ROUGH_TOTAL, 2.0))
        val vape = base.copy(vaping = VapeDay()).resolveMissed(Habit.VAPING, MissedDayChoice.ROUGH_TOTAL, 3.0)
        assertEquals(3, vape?.count)
    }

    @Test fun roughDaysCanHaveRememberedEntriesAddedAndRemoved() {
        val rough = base.copy(actual = listOf(600), status = DayStatus.ROUGH, rough = 4)
        val added = rough.addToFinishedDay(900)
        assertEquals(listOf(600, 900), added.actual)
        assertEquals(5, added.count)
        val removed = added.deleteEntry(Habit.CIGARETTES, 0)
        assertEquals(listOf(900), removed.actual)
        assertEquals(4, removed.count)
        assertEquals(DayStatus.ROUGH, removed.status)
        assertSame(base, base.addToFinishedDay(900))
    }

    @Test fun oldPouchWellbeingMovesToTheDaySoEveryHabitSharesIt() {
        val old = base.copy(pouches = PouchCheckIn(listOf(PouchProduct("ZYN", 6.0)), emptyList(), craving = 6, trigger = "Boredom"))
        val moved = old.withWellbeingFromPouches()
        assertEquals(6, moved.craving)
        assertEquals("Boredom", moved.trigger)
        val newer = old.copy(craving = 2)
        assertSame(newer, newer.withWellbeingFromPouches())
        assertSame(base, base.withWellbeingFromPouches())
    }

    private val zyn = PouchProduct("ZYN", 6.0, 10)
    private val velo = PouchProduct("VELO", 4.0, 20)

    @Test fun validPouchDayIsUnchangedWhenRepaired() {
        val day = base.copy(actual = listOf(480, 600), pouches = PouchCheckIn(listOf(zyn, velo), listOf(zyn, velo)))
        assertSame(day, day.withRepairedPouches())
        assertSame(base, base.withRepairedPouches())
    }

    @Test fun shortPouchListIsPaddedSoEditingDoesNotCrash() {
        val day = base.copy(actual = listOf(480, 600, 720), pouches = PouchCheckIn(listOf(zyn, velo), listOf(velo)))
        val repaired = day.withRepairedPouches()
        assertEquals(listOf(velo, velo, velo), requireNotNull(repaired.pouches).used)
        val edited = repaired.editActual(0, 800, from = 800)
        assertEquals(listOf(600, 720, 800), edited.actual)
        assertEquals(3, requireNotNull(edited.pouches).used.size)
    }

    @Test fun longPouchListIsTrimmedToLoggedTimes() {
        val day = base.copy(actual = listOf(480), pouches = PouchCheckIn(listOf(zyn), listOf(zyn, velo)))
        assertEquals(listOf(zyn), requireNotNull(day.withRepairedPouches().pouches).used)
    }

    @Test fun missingProductsAreRebuiltOrLeftForTodayToRecreate() {
        val fromUsed = base.copy(actual = listOf(480), pouches = PouchCheckIn(emptyList(), listOf(velo))).withRepairedPouches()
        assertEquals(listOf(velo), requireNotNull(fromUsed.pouches).products)
        assertEquals(listOf(480, 540), fromUsed.copy(status = DayStatus.OPEN).log(540, index = null).actual)
        val empty = base.copy(pouches = PouchCheckIn(emptyList(), emptyList())).withRepairedPouches()
        assertNull(empty.pouches)
    }

    @Test fun replacingAPouchProductRemovesTheOldOneAndMovesTodaysLog() {
        val lime = PouchProduct("Tangy Lime", 6.0, 20)
        val mango = PouchProduct("Tropical Mango", 6.0, 10)
        val data = PouchCheckIn(listOf(lime, mango), listOf(lime, lime, mango))

        val fixed = data.replaceProduct(0, "Tropical Mango", 6.0, 15)

        assertEquals(listOf("Tropical Mango"), fixed.products.map { it.name })
        assertTrue(fixed.used.all { it.name == "Tropical Mango" })
        assertEquals(15, fixed.remaining(fixed.products.single()))
        assertEquals(listOf("Tropical Mango"), fixed.carryForward().products.map { it.name })
    }

    @Test fun renamingKeepsOtherProductsAndPosition() {
        val a = PouchProduct("A", 4.0, 5)
        val b = PouchProduct("B", 8.0, 5)
        val renamed = PouchCheckIn(listOf(a, b), listOf(b)).replaceProduct(1, "C", 8.0, null)
        assertEquals(listOf("A", "C"), renamed.products.map { it.name })
        assertEquals("C", renamed.used.single().name)
        assertNull(renamed.remaining(renamed.products[1]))
    }

    @Test fun addingAProductKeepsTheExistingOne() {
        val a = PouchProduct("A", 4.0, 5)
        val added = PouchCheckIn(listOf(a), emptyList()).addProduct("B", 6.0, 3)
        assertEquals(listOf("A", "B"), added.products.map { it.name })
    }

    @Test fun deletingAPouchMovesTodaysLogAndKeepsStockLeft() {
        val lime = PouchProduct("Tangy Lime", 6.0, 20)
        val mango = PouchProduct("Tropical Mango", 6.0, 12)
        val data = PouchCheckIn(listOf(lime, mango), listOf(lime, lime, mango))
        val before = data.remaining(mango)

        val fixed = data.removeProduct(0)

        assertEquals(listOf("Tropical Mango"), fixed.products.map { it.name })
        assertTrue(fixed.used.all { it.name == "Tropical Mango" })
        assertEquals(before, fixed.remaining(fixed.products.single()))
        assertEquals(listOf("Tropical Mango"), fixed.carryForward().products.map { it.name })
    }

    @Test fun theLastPouchCantBeDeleted() {
        val only = PouchCheckIn(listOf(PouchProduct("A", 4.0)), emptyList())
        assertEquals(only, only.removeProduct(0))
    }

    @Test fun pouchHabitShowsTheHabitTypeNotTheProduct() {
        val profile = Profile("Dan", "Velo Tangy Lime", 6.0, 10, 480, 1380, Goal.CUT_DOWN, "", 0.5)
        assertEquals("Nicotine Pouches / Snus", profile.habitLabel)
        assertEquals("Velo Tangy Lime", profile.habitName)
    }
}
