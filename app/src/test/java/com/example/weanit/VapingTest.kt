package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class VapingTest {
    @Test
    fun wholeDayEstimatesOverrideEntriesAndCounterOverridesPuffEstimates() {
        val day = VapeDay(entries = listOf(VapeEntry(600, puffs = 4), VapeEntry(700, puffs = 6)))
        assertEquals(2, day.sessions)
        assertEquals(10L, day.puffs)
        val estimated = day.copy(roughSessions = 8, roughPuffs = 40L)
        assertEquals(8, estimated.sessions)
        assertEquals(40L, estimated.puffs)
        assertEquals(35L, estimated.copy(counterPuffs = 35L).puffs)
    }

    @Test
    fun uncountedCheckInPreservesStreakWithoutMarkingTheDayVapeFree() {
        val day = Day("2026-12-02", 6, 0, 1440, 0, status = DayStatus.FINISHED, vaping = VapeDay())
        assertTrue(day.isCheckedIn())
        assertNull(day.usageTotal)
        assertFalse(isOnPlan(day))
        assertTrue(isOnPlan(day.copy(vaping = VapeDay(withinPlan = true, planned = true))))
    }

    @Test
    fun estimationAndStrengthDatesDoNotOverrideTheDailySessionSchedule() {
        assertEquals(6, estimatedVapeSessions(1140, 1170, 5))
        assertNull(estimatedVapeSessions(1170, 1140, 5))
        val draft = PlanDraft(Goal.QUIT, "12", start = "2026-12-02", end = "2027-01-02",
            pouchStrength = "10", lowerStrengths = "6, 0", vaping = true,
            vapeStrengthDates = "10-12-2026, 21-12-2026")
        val plan = requireNotNull(draft.plan())
        assertEquals(draft.copy(lowerStrengths = "", vapeStrengthDates = "").plan()?.steps, plan.steps)
        assertEquals(6.0, requireNotNull(plan.strengthOn("2026-12-10")), 0.001)
        assertEquals(0.0, requireNotNull(plan.strengthOn("2026-12-21")), 0.001)
        assertNull(plan.strengthOn("2027-01-02"))
    }

    @Test
    fun finishingDisposableSavesOnlyItsEntriesAndDoesNotReuseThemForTheNextDevice() {
        val date = "2026-12-02"
        val product = VapeProduct("Mint", opened = date)
        val day = Day(date, 10, 0, 1440, 0, vaping = VapeDay(entries = listOf(
            VapeEntry(500, puffs = 12, productLabel = "Mint", productIndex = 0),
            VapeEntry(510, puffs = 90, productLabel = "Mint", productIndex = 1),
            VapeEntry(550, puffs = 5, productLabel = "Mint", productIndex = 0)
        )))
        val history = mapOf(date to day)
        val first = product.finishDisposable(history, date, date, 525, 0)
        assertEquals(12L, first.cycles.single().puffs)
        assertNull(first.opened)
        val next = first.copy(opened = date, openedMinute = 526)
        val finished = next.finishDisposable(history, date, date, 560, 0)
        assertEquals(listOf(12L, 5L), finished.cycles.map { it.puffs })
    }
}
