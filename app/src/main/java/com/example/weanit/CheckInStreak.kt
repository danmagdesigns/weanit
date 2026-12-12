package com.example.weanit

internal fun Day.isCheckedIn(): Boolean =
    status == DayStatus.FINISHED || (status == DayStatus.ROUGH && usageTotal != null) ||
        (status == DayStatus.OPEN && (actual.isNotEmpty() || drinks.isNotEmpty() || vaping?.sessions != null || vaping?.counterPuffs != null || vaping?.liquidMl != null))

internal fun checkInStreak(days: Map<String, Day>, today: String): Int {
    var date = if (days[today]?.isCheckedIn() == true) today else shiftDate(today, -1)
    var count = 0
    while (days[date]?.isCheckedIn() == true) {
        count++
        date = shiftDate(date, -1)
    }
    return count
}

internal fun Tracker.hasCheckInStreakAtRisk(today: String): Boolean {
    val yesterday = shiftDate(today, -1)
    val histories = listOf(days) + otherPlans.map { it.days }
    return histories.any { it[yesterday]?.isCheckedIn() == true && it[today]?.isCheckedIn() != true }
}
