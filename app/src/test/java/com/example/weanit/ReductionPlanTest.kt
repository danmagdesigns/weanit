package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class ReductionPlanTest {
    @Test
    fun cutDownStartsSmallAndKeepsTheTargetAfterTheEndDate() {
        val draft = PlanDraft(Goal.CUT_DOWN, "20", "5", "2026-12-02", "2027-02-02")
        val plan = requireNotNull(draft.plan())

        assertEquals(20, plan.capOn("2026-12-01"))
        assertEquals(18, plan.capOn("2026-12-02"))
        assertTrue(plan.steps.zipWithNext().all { (a, b) -> a.date < b.date && a.cap >= b.cap })
        assertTrue(plan.capOn("2027-02-01") > 5)
        assertEquals(5, plan.capOn("2027-02-02"))
        assertEquals(5, plan.capOn("2027-02-03"))
    }

    @Test
    fun quitUsesZeroOnTheExactTargetDateAndRejectsRisingCustomSteps() {
        val draft = PlanDraft(Goal.QUIT, "20", start = "2026-12-02", end = "2026-12-16")
        val plan = requireNotNull(draft.plan())
        assertEquals(0, plan.capOn("2026-12-16"))
        assertTrue(plan.capOn("2026-12-15") > 0)
        assertNull(draft.copy(customSteps = arrayListOf(PlanStep("2026-12-02", 15), PlanStep("2026-12-04", 16))).plan())
        val edited = draft.copy(customSteps = arrayListOf(PlanStep("2026-12-02", 19), PlanStep("2026-12-04", 12)))
        assertEquals(12, requireNotNull(edited.plan()).capOn("2026-12-05"))
    }

    @Test
    fun pouchStrengthsFollowStartingLabelAndAllowCustomLowerStrengths() {
        val draft = PlanDraft(Goal.QUIT, "6", start = "2026-12-02", end = "2027-01-02", pouchStrength = "10")
        val plan = requireNotNull(draft.plan())
        assertEquals(listOf(10.0, 6.0, 4.0, 3.0, 1.5), plan.strengths.map { it.mg })
        assertEquals(10.0, plan.strengthOn("2026-12-02") ?: -1.0, 0.001)
        assertNull(plan.strengthOn("2027-01-02"))
        val custom = requireNotNull(draft.copy(lowerStrengths = "8, 4, 2.5").plan())
        assertEquals(listOf(10.0, 8.0, 4.0, 2.5), custom.strengths.map { it.mg })
        assertNull(draft.copy(lowerStrengths = "6, 8").plan())
    }
}
