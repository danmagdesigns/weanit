package com.example.weanit

import org.junit.Assert.*
import org.junit.Test

class CheckInStreakTest {
    @Test
    fun streakSurvivesUntilMidnightAndResetsAfterAMissedDay() {
        val first = Day("2026-12-01", 5, 60, 1320, 480).finish()
        val second = first.copy(date = "2026-12-02", status = DayStatus.OPEN, actual = listOf(480))
        val history = mapOf(first.date to first, second.date to second)
        assertEquals(2, checkInStreak(history, "2026-12-02"))
        assertEquals(2, checkInStreak(history, "2026-12-03"))
        assertEquals(0, checkInStreak(history, "2026-12-04"))
    }

    @Test
    fun openingAScheduleDoesNotCountButLoggingADrinkDoes() {
        val day = Day("2026-12-02", 5, 60, 1320, 480)
        assertFalse(day.isCheckedIn())
        assertFalse(day.copy(status = DayStatus.UNLOGGED).isCheckedIn())
        assertTrue(day.finish().isCheckedIn())
        assertTrue(day.copy(drinks = listOf(DrinkLog("Wine", 720, 1.0))).isCheckedIn())
    }
}
