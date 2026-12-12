package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class WeedTest {
    private val date = "2026-12-01"
    private val profile = Profile("", "Weed", 0.0, 4, 600, 1380, Goal.CUT_DOWN, "", 2.5, date, habit = Habit.WEED)
    private val joint = WeedUse(WeedMethod.JOINT_WITH_TOBACCO, 0.2)
    private val bong = WeedUse(WeedMethod.BONG, 0.1)
    private val brownie = WeedUse(WeedMethod.FOOD, 1.0)

    /** A weed day with these (minute, use) entries logged while open, then given [status]. */
    private fun day(on: String, status: DayStatus = DayStatus.FINISHED, vararg entries: Pair<Int, WeedUse>): Day =
        entries.fold(Day(on, 4, 60, 1380, 600, weed = WeedDay(emptyList()))) { day, (minute, use) -> day.log(minute, use = use) }
            .copy(status = status)

    @Test fun loggingKeepsUsesLinedUpWithTimes() {
        val logged = day(date, DayStatus.OPEN, 900 to joint, 600 to bong)
        assertEquals(listOf(600, 900), logged.actual)
        assertEquals(listOf(bong, joint), logged.weed?.uses)
        val edited = logged.editActual(0, 1000, from = 1000)
        assertEquals(listOf(900, 1000), edited.actual)
        assertEquals(listOf(joint, bong), edited.weed?.uses)
        assertEquals(listOf(bong), edited.deleteEntry(Habit.WEED, 0).weed?.uses)
        val finished = edited.finish().addToFinishedDay(1200)
        assertEquals(WeedUse(null), finished.weed?.uses?.last())
    }

    @Test fun repairPadsAndTrimsUses() {
        val short = Day(date, 4, 60, 1380, 600, actual = listOf(600, 700), weed = WeedDay(listOf(joint)))
        assertEquals(listOf(joint, WeedUse(null)), short.withRepairedWeed().weed?.uses)
        val long = short.copy(actual = emptyList())
        assertEquals(emptyList<WeedUse>(), long.withRepairedWeed().weed?.uses)
        val plain = base()
        assertSame(plain, plain.withRepairedWeed())
    }

    private fun base() = Day(date, 4, 60, 1380, 600)

    @Test fun stockStartsFromLatestReadingAndAddsPurchases() {
        val setup = WeedSetup(WeedMethod.JOINT_WITH_TOBACCO, WeedTracking.STOCK)
            .recordReading(date, 480, WeedUnit.GRAMS, 1.0)
            .recordPurchase(date, 720, WeedUnit.GRAMS, 3.5, 35.0)
        val days = listOf(
            day(date, DayStatus.FINISHED, 600 to joint, 1500 to joint, 700 to brownie),
            day(shiftDate(date, -1), DayStatus.FINISHED, 900 to joint)
        )
        assertEquals(1.0 + 3.5 - 0.4, requireNotNull(setup.stockLeft(days, WeedUnit.GRAMS)), 1e-9)
        assertNull(setup.stockLeft(days, WeedUnit.PIECES))
        val weighed = setup.recordReading(shiftDate(date, 1), 0, WeedUnit.GRAMS, 2.0)
        assertEquals(1.8, requireNotNull(weighed.stockLeft(days, WeedUnit.GRAMS)), 1e-9)
    }

    @Test fun withoutReadingStockCountsFromFirstPurchase() {
        val setup = WeedSetup(WeedMethod.FOOD, WeedTracking.STOCK).recordPurchase(date, 600, WeedUnit.PIECES, 6.0, 12.0)
        val days = listOf(day(date, DayStatus.FINISHED, 500 to brownie, 700 to brownie))
        assertEquals(5.0, requireNotNull(setup.stockLeft(days, WeedUnit.PIECES)), 1e-9)
    }

    @Test fun priceSpentAndSavingsUseRealPurchases() {
        val setup = WeedSetup(WeedMethod.JOINT_WITH_TOBACCO, WeedTracking.STOCK)
            .recordPurchase(date, 600, WeedUnit.GRAMS, 3.5, 35.0)
            .recordPurchase(date, 700, WeedUnit.GRAMS, 3.5, 30.0)
        assertEquals(65.0 / 7.0, requireNotNull(setup.pricePerUnit(WeedUnit.GRAMS)), 1e-9)
        assertEquals(65.0, setup.spent, 1e-9)
        val weedProfile = profile.copy(weed = setup.copy(stock = listOf(setup.stock.first())))
        val finished = day(date, DayStatus.FINISHED, 600 to joint, 800 to WeedUse(WeedMethod.OTHER))
        // Usual day: 4 sessions x 2.50 = 10.00. Today: 0.2 g x 10.00 + one unmeasured session at 2.50 = 4.50.
        assertEquals(5.5, weedProfile.weedSavings(listOf(finished, day(shiftDate(date, 1), DayStatus.OPEN))), 1e-9)
        assertEquals((4 - 2) * 2.5, profile.weedSavings(listOf(finished)), 1e-9)
    }

    @Test fun lastUseAndAmountFeedSameAsLastTime() {
        val days = listOf(day(date, DayStatus.FINISHED, 600 to joint, 900 to WeedUse(WeedMethod.BONG, null), 1000 to WeedUse(null)))
        assertEquals(WeedUse(WeedMethod.BONG, null), lastWeedUse(days))
        assertEquals(0.2, requireNotNull(lastWeedAmount(days, WeedMethod.JOINT_WITH_TOBACCO)), 1e-9)
        assertNull(lastWeedAmount(days, WeedMethod.BONG))
        assertEquals(mapOf(WeedUnit.GRAMS to 0.2), days.first().weedTotals())
    }

    @Test fun draftCreatesSetupWithStartingStock() {
        assertNull(WeedDraft().setup(null, date, 600))
        assertFalse(WeedDraft(WeedMethod.JOINT, stockNow = "abc").valid)
        val setup = requireNotNull(WeedDraft(WeedMethod.JOINT, WeedTracking.STOCK, "3.5").setup(null, date, 600))
        assertEquals(3.5, requireNotNull(setup.stockLeft(emptyList(), WeedUnit.GRAMS)), 1e-9)
        val sessions = requireNotNull(WeedDraft(WeedMethod.BONG, WeedTracking.SESSIONS, "3.5").setup(null, date, 600))
        assertTrue(sessions.stock.isEmpty())
        val changed = requireNotNull(WeedDraft(WeedMethod.BONG, WeedTracking.STOCK).setup(setup, date, 700))
        assertEquals(setup.stock, changed.stock)
    }

    @Test fun stockCheckAndTobaccoOfferRules() {
        val setup = WeedSetup(WeedMethod.JOINT_WITH_TOBACCO, WeedTracking.STOCK)
        assertTrue(setup.stockCheckDue(date))
        assertFalse(setup.copy(stockCheckSkipped = date).stockCheckDue(date))
        assertFalse(setup.recordReading(date, 600, WeedUnit.GRAMS, 1.0).stockCheckDue(date))
        assertFalse(setup.copy(tracking = WeedTracking.AMOUNTS).stockCheckDue(date))
        val tracker = Tracker(profile.copy(weed = setup))
        assertFalse(tracker.offersTobaccoAlongsideWeed(shiftDate(date, 6)))
        assertTrue(tracker.offersTobaccoAlongsideWeed(shiftDate(date, 7)))
        assertFalse(Tracker(profile.copy(weed = setup.copy(tobaccoOfferAnswered = true))).offersTobaccoAlongsideWeed(shiftDate(date, 9)))
        assertFalse(Tracker(profile.copy(weed = setup.copy(mainMethod = WeedMethod.BONG))).offersTobaccoAlongsideWeed(shiftDate(date, 9)))
        val withTobacco = tracker.copy(otherPlans = listOf(HabitPlan(profile.copy(habit = Habit.CIGARETTES), emptyMap(), emptySet())))
        assertFalse(withTobacco.offersTobaccoAlongsideWeed(shiftDate(date, 9)))
    }

    @Test fun labels() {
        assertEquals("Joint with tobacco · 0.2 g", joint.label())
        assertEquals("Food, e.g. brownies · 1 piece", brownie.label())
        assertEquals("Method not recorded", WeedUse(null).label())
    }
}
