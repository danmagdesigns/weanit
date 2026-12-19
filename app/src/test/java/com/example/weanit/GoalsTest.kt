package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class GoalsTest {
    private val start = "2026-11-02"
    // Someone who used 40 pouches a day, now on a plan step of 20, first pouch after 10:00.
    private val profile = Profile("", "ZYN", 6.0, 40, 600, 1320, Goal.CUT_DOWN, "", 0.25, start)
    private val tracker = Tracker(profile)
    private fun day(date: String, vararg times: Int, status: DayStatus = DayStatus.FINISHED) =
        Day(date, cap = 20, spacing = 30, bedtime = 1320, first = 600, actual = times.toList(), status = status)

    @Test fun capComesFromTheUsersOwnPlanAndIsWordedForTheHabit() {
        val goals = tracker.goalsFor(day(start, 600, 640))
        assertEquals("One 30m break", profile.dailyGoalLabel(goals[0]))
        assertEquals("20 pouches or fewer today", profile.dailyGoalLabel(goals[1]))
        assertEquals("First pouch at 09:45 or later", profile.dailyGoalLabel(goals[2]))
        assertTrue(goals.allMet())
    }

    @Test fun openDayTicksFirstUseOnceTheTimePassesAndKeepsTheRestOnTrack() {
        val open = day(start, status = DayStatus.OPEN)
        assertEquals(GoalState.ON_TRACK, tracker.goalsFor(open, now = 540)[2].state)
        val later = tracker.goalsFor(open, now = 610)
        assertEquals(GoalState.DONE, later[2].state)
        assertEquals(GoalState.ON_TRACK, later[0].state)
        assertEquals(GoalState.ON_TRACK, later[1].state)
    }

    @Test fun oneLongGapTicksSpacingStraightAwayAndOddSpacingIsRounded() {
        // Dan's day: plan spacing 2 h 48 min, pouches at 08:45 and 12:26 (almost 4 hours apart).
        val open = day(start, 525, 746, status = DayStatus.OPEN).copy(spacing = 168)
        val goals = tracker.goalsFor(open, now = 750)
        assertEquals(GoalState.DONE, goals[0].state)
        assertEquals("One 2h 45m break", profile.dailyGoalLabel(goals[0]))
        assertEquals("One break of 2 hours 45 min between pouches", profile.dailyGoalSpoken(goals[0]))
        // A short gap later in the day doesn't undo it.
        assertEquals(GoalState.DONE, tracker.goalsFor(open.copy(actual = listOf(525, 746, 760)), now = 770)[0].state)
    }

    @Test fun firstUseFollowsYesterdaysRealStartWithLeeway() {
        val yesterday = shiftDate(start, -1)
        val history = tracker.copy(days = mapOf(yesterday to day(yesterday, 525, 746)))
        // Usual time says 10:00 but yesterday started at 08:45, so today's goal is 08:30 or later.
        assertEquals(510, history.firstUseTarget(start, 600))
        assertEquals("First pouch at 08:30 or later", profile.dailyGoalLabel(history.goalsFor(day(start, 520))[2]))
        assertEquals(GoalState.DONE, history.goalsFor(day(start, 520))[2].state)
    }

    @Test fun missedGoalsAndRoughDaysAreShownFairly() {
        val goals = tracker.goalsFor(day(start, *IntArray(21) { 500 + it * 10 }))
        assertEquals(listOf(GoalState.MISSED, GoalState.MISSED, GoalState.MISSED), goals.map { it.state })
        val rough = day(start, status = DayStatus.ROUGH).copy(rough = 12)
        assertTrue(tracker.goalsFor(rough).all { it.state == GoalState.NOT_COUNTED })
    }

    @Test fun alcoholUsesTheUsersOwnGoals() {
        val alcohol = profile.copy(habit = Habit.ALCOHOL, alcoholGoals = AlcoholGoals(2.5, 60, 18 * 60))
        val drinks = Day(start, 0, 0, 1440, 0, status = DayStatus.FINISHED,
            drinks = listOf(DrinkLog("Beer", 1100, 1.2), DrinkLog("Beer", 1170, 1.2)))
        val goals = Tracker(alcohol).goalsFor(drinks)
        assertEquals("One 1h break", alcohol.dailyGoalLabel(goals[0]))
        assertEquals("2.5 units or fewer today", alcohol.dailyGoalLabel(goals[1]))
        assertEquals("First drink at 17:45 or later", alcohol.dailyGoalLabel(goals[2]))
        assertTrue(goals.allMet())
        assertTrue(Tracker(profile.copy(habit = Habit.ALCOHOL)).goalsFor(drinks).all { it.state == GoalState.NOT_COUNTED })
    }

    @Test fun streaksCountBackToBackPerfectDaysOnly() {
        val days = listOf(0, 1, 2, 4, 5).map { shiftDate(start, it) }.associateWith { day(it, 650) } +
            (shiftDate(start, 3) to day(shiftDate(start, 3), 500))
        val history = tracker.copy(days = days)
        assertEquals(3, history.longestGoalStreak())
        assertEquals(5, history.perfectDayCount())
        assertTrue(CoinMilestone.GOAL_STREAK_3.progress(history) >= CoinMilestone.GOAL_STREAK_3.target)
        assertEquals(0, CoinMilestone.PERFECT_DAY.progress(history.copy(goalsEnabled = false)))
    }

    @Test fun goalsOnlyCountFromWhenTheyStartedSoOldHistoryEarnsNoGoalCoins() {
        val days = (0..9).map { shiftDate(start, it) }.associateWith { day(it, 650) }
        val since = shiftDate(start, 8)
        val history = Tracker(profile.copy(goalsSince = since), days = days)
        assertEquals(2, history.perfectDayCount())
        assertEquals(2, history.longestGoalStreak())
        assertTrue(history.goalsFor(day(start, 650)).all { it.state == GoalState.NOT_COUNTED })
        assertFalse(CoinMilestone.GOAL_STREAK_3.id in history.unlockedCoins())
        assertTrue(CoinMilestone.PERFECT_DAY.id in history.unlockedCoins())
        // A week that goals arrived part-way through counts only from that day.
        assertEquals(2, history.weeklyGoals(shiftDate(start, 7), shiftDate(start, 10))[0].value)
        // Goal coins sit together just before On Plan: daily goals first, then weekly goals.
        val order = CoinMilestone.entries.map { it.id }
        assertEquals(order.indexOf("on-plan") - 1, order.indexOf("perfect-month"))
        val goalPositions = CoinMilestone.entries.filter { it.isGoalCoin }.map { order.indexOf(it.id) }
        assertEquals((goalPositions.min()..goalPositions.max()).toList(), goalPositions.sorted())
    }

    @Test fun weeklyGoalsUseLastWeeksCravingsAndCountToolUses() {
        val lastWeek = (0..6).map { shiftDate(start, it) }.associateWith { day(it, 650).copy(craving = 6) }
        val thisWeekStart = shiftDate(start, 7)
        val thisWeek = (0..6).map { shiftDate(thisWeekStart, it) }.associateWith {
            day(it, 650).copy(craving = 4)
        }
        val uses = mapOf(thisWeekStart to 2, shiftDate(thisWeekStart, 3) to 1)
        val history = Tracker(profile.copy(cravingToolUses = uses), days = lastWeek + thisWeek)
        assertEquals(6, history.cravingTarget(thisWeekStart))
        val goals = history.weeklyGoals(thisWeekStart, today = shiftDate(thisWeekStart, 8))
        assertEquals(listOf(GoalState.DONE, GoalState.DONE, GoalState.DONE), goals.map { it.state })
        assertEquals(thisWeekStart, profile.weekStart(shiftDate(thisWeekStart, 6)))
        assertEquals(1, history.perfectWeekCount(shiftDate(thisWeekStart, 8)))
        // The weekly goal coins count every weekly goal met, and Perfect Weeks in a row.
        assertTrue(history.weeklyGoalsMet(shiftDate(thisWeekStart, 8)) >= 3)
        assertEquals(1, history.longestPerfectWeekRun(shiftDate(thisWeekStart, 8)))
        assertTrue(CoinMilestone.WEEKLY_WIN.id in history.unlockedCoins())
        assertFalse(CoinMilestone.PERFECT_MONTH.id in history.unlockedCoins())
        assertEquals(0, CoinMilestone.WEEKLY_10.progress(history.copy(goalsEnabled = false)))
    }

    @Test fun noticesNameEachGoalAndCombineWhenAllAreMet() {
        val today = "2026-11-03"
        val notices = tracker.copy(days = mapOf(today to day(today, 650))).completedGoalNotices(today, 700)
        assertTrue(notices.keys.any { it.endsWith(":$today:ALL") })
        assertTrue(notices.keys.none { it.endsWith(":$today:CAP") })
        assertTrue(tracker.copy(goalsEnabled = false).completedGoalNotices(today, 700).isEmpty())
    }

    @Test fun planReminderSaysWhatChangesThisWeek() {
        val plan = ReductionPlan(start, 20, listOf(PlanStep(start, 20), PlanStep(shiftDate(start, 3), 18), PlanStep("2026-12-30", 10)))
        val planned = Tracker(profile.copy(reductionPlan = plan))
        assertEquals("Plan step: your daily cap changes to 18 on 05-11-2026.", planned.planReminder(start))
        assertEquals("Plan step: your daily cap stays at 18 pouches this week.", planned.planReminder(shiftDate(start, 7)))
    }
}
