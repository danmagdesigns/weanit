package com.example.weanit

import java.util.Locale

/*
 * Daily and weekly goals. Every habit gets the same three daily goals and the same weekly goals,
 * worded for that habit. Targets always come from the user's own plan, never fixed numbers.
 * Goals are ticked automatically from what is logged: there is nothing to tick by hand.
 */

/** Alcohol has no reduction plan, so its daily goal targets are chosen by the user. */
internal data class AlcoholGoals(val dailyLimit: Double, val gapMinutes: Int, val firstMinute: Int)

internal enum class GoalKind { SPACING, CAP, FIRST_USE }

internal enum class GoalState(val spoken: String) {
    DONE("Done"), ON_TRACK("On track"), MISSED("Not this time"), NOT_COUNTED("Not counted")
}

internal data class DailyTargets(val cap: Double?, val spacing: Int?, val first: Int?)

internal data class DailyGoal(val kind: GoalKind, val state: GoalState, val cap: Double? = null, val minutes: Int? = null)

internal const val DAILY_GOAL_COUNT = 3
internal const val WEEKLY_CAP_DAYS = 5
internal const val WEEKLY_TOOL_USES = 3
internal const val MIN_RATED_DAYS = 3
internal const val DEFAULT_CRAVING_TARGET = 5
internal const val MIN_CRAVING_TARGET = 2
/** First-use goals allow this much leeway, so being a few minutes early still counts. */
internal const val FIRST_USE_GRACE = 15
/** Spacing goals are rounded down to the nearest quarter hour, so "2 hours 48 min" becomes "2 hours 45 min". */
internal const val SPACING_STEP = 15

/** The word used for one use in goal labels: "pouch", "drink", "session". */
internal val Profile.eventUnit: String get() = if (habit == Habit.ALCOHOL) "drink" else unit
internal val Profile.eventUnits: String get() = if (habit == Habit.ALCOHOL) "drinks" else units

/** The spacing a plan without one would suggest: the waking day shared between the cap. */
internal fun Profile.planSpacing(cap: Int): Int =
    ((minOf(bedtime, 1440) - first) / cap.coerceAtLeast(1)).coerceIn(15, 180)

/** Today's goal targets, taken from the user's own plan for that day. */
internal fun Tracker.dailyTargets(day: Day): DailyTargets {
    val setup = profile ?: return DailyTargets(null, null, null)
    val planned = plannedTargets(setup, day)
    return planned.copy(
        spacing = planned.spacing?.let { (it / SPACING_STEP * SPACING_STEP).coerceAtLeast(SPACING_STEP) },
        first = planned.first?.let { firstUseTarget(day.date, it) }
    )
}

/**
 * The first-use goal follows the user's real routine: no earlier than yesterday's first use, or their
 * usual time if that is earlier, less a little leeway. It never asks for a jump all at once.
 */
internal fun Tracker.firstUseTarget(date: String, usual: Int): Int {
    val yesterday = days[shiftDate(date, -1)]
        ?.takeIf { it.status == DayStatus.FINISHED && it.goalsCounted }
        ?.goalUseMinutes()?.firstOrNull()
    return (minOf(usual, yesterday ?: usual) - FIRST_USE_GRACE).coerceAtLeast(0)
}

private fun Tracker.plannedTargets(setup: Profile, day: Day): DailyTargets {
    return when (setup.habit) {
        Habit.ALCOHOL -> setup.alcoholGoals?.let { DailyTargets(it.dailyLimit, it.gapMinutes, it.firstMinute) }
            ?: DailyTargets(null, null, null)
        Habit.VAPING -> {
            val cap = when {
                day.vaping?.planned == true -> day.cap
                setup.reductionPlan != null || setup.baseline > 0 -> suggestedCap(day.date)
                else -> null
            }
            DailyTargets(cap?.toDouble(), setup.vape?.minimumGap ?: cap?.let { setup.planSpacing(it) }, setup.first)
        }
        else -> DailyTargets(day.cap.toDouble(), day.spacing.takeIf { it > 0 } ?: setup.planSpacing(day.cap), setup.first)
    }
}

/** Times of each logged use, in minutes from the start of the day (1440 and above is after midnight). */
internal fun Day.goalUseMinutes(): List<Int> = when {
    vaping != null -> vaping.entries.map { it.start }
    drinks.isNotEmpty() -> drinks.map { it.minute }
    else -> actual
}.sorted()

internal fun Day.goalAmount(): Double = when {
    vaping != null -> vaping.entries.sumOf { it.sessions }.toDouble()
    drinks.isNotEmpty() -> drinks.sumOf { it.units }
    else -> actual.size.toDouble()
}

/** Rough, unlogged and total-only days have no times to judge, so they are never counted against anyone. */
internal val Day.goalsCounted: Boolean get() =
    (status == DayStatus.OPEN || status == DayStatus.FINISHED) &&
        rough == null && alcoholTotal == null && vaping?.roughSessions == null

/**
 * The three daily goals for [day]. [now] is the current minute in the day's own clock (after midnight is
 * 1440 and above); it is only used while the day is open.
 */
internal fun Day.dailyGoals(targets: DailyTargets, now: Int? = null): List<DailyGoal> {
    if (!goalsCounted) return listOf(
        DailyGoal(GoalKind.SPACING, GoalState.NOT_COUNTED, minutes = targets.spacing),
        DailyGoal(GoalKind.CAP, GoalState.NOT_COUNTED, cap = targets.cap),
        DailyGoal(GoalKind.FIRST_USE, GoalState.NOT_COUNTED, minutes = targets.first)
    )
    val finished = status == DayStatus.FINISHED
    val times = goalUseMinutes()
    // Spacing is met by one long enough gap during the day, not every gap.
    // A day with fewer than two uses has no short gaps at all, so it counts once finished.
    val spacing = targets.spacing?.takeIf { it > 0 }?.let { gap ->
        when {
            times.zipWithNext().any { (earlier, later) -> later - earlier >= gap } -> GoalState.DONE
            finished -> if (times.size < 2) GoalState.DONE else GoalState.MISSED
            else -> GoalState.ON_TRACK
        }
    } ?: GoalState.NOT_COUNTED
    val cap = targets.cap?.let { limit ->
        when {
            goalAmount() > limit + 1e-9 -> GoalState.MISSED
            finished -> GoalState.DONE
            else -> GoalState.ON_TRACK
        }
    } ?: GoalState.NOT_COUNTED
    val first = targets.first?.let { earliest ->
        val firstUse = times.firstOrNull()
        when {
            firstUse != null -> if (firstUse >= earliest) GoalState.DONE else GoalState.MISSED
            finished || (now != null && now >= earliest) -> GoalState.DONE
            else -> GoalState.ON_TRACK
        }
    } ?: GoalState.NOT_COUNTED
    return listOf(
        DailyGoal(GoalKind.SPACING, spacing, minutes = targets.spacing),
        DailyGoal(GoalKind.CAP, cap, cap = targets.cap),
        DailyGoal(GoalKind.FIRST_USE, first, minutes = targets.first)
    )
}

/** The first day goals count for this habit. */
internal val Profile.goalsStart: String get() = maxOf(trackingSince, goalsSince)

/** True for days from when goals started counting. Earlier days are left out of goals and goal coins. */
internal fun Tracker.goalsApply(date: String): Boolean = profile?.let { date >= it.goalsStart } ?: false

internal fun Tracker.goalsFor(day: Day, now: Int? = null): List<DailyGoal> =
    if (!goalsApply(day.date)) day.copy(status = DayStatus.UNLOGGED).dailyGoals(dailyTargets(day))
    else day.dailyGoals(dailyTargets(day), if (day.status == DayStatus.OPEN) now else null)

internal fun List<DailyGoal>.met(): Int = count { it.state == GoalState.DONE }
internal fun List<DailyGoal>.allMet(): Boolean = size == DAILY_GOAL_COUNT && all { it.state == GoalState.DONE }

internal fun Tracker.isPerfectDay(day: Day): Boolean = day.status == DayStatus.FINISHED && goalsFor(day).allMet()

internal fun Tracker.perfectDayCount(): Int = days.values.count(::isPerfectDay)

/** Total single daily goals met on finished days. */
internal fun Tracker.dailyGoalsMet(): Int =
    days.values.filter { it.status == DayStatus.FINISHED }.sumOf { goalsFor(it).met() }

/** The longest run of back-to-back days with every daily goal met. */
internal fun Tracker.longestGoalStreak(): Int {
    var best = 0
    var run = 0
    var previous: String? = null
    days.values.filter(::isPerfectDay).map { it.date }.sorted().forEach { date ->
        run = if (previous != null && shiftDate(requireNotNull(previous), 1) == date) run + 1 else 1
        best = maxOf(best, run)
        previous = date
    }
    return best
}

/** The current minute in [day]'s own clock: yesterday's carried-over day counts after midnight as 1440 and up. */
internal fun goalNow(day: Day, calendarDate: String, minute: Int): Int = when {
    day.date == calendarDate -> minute
    day.date == shiftDate(calendarDate, -1) -> minute + 1440
    day.date < calendarDate -> 2 * 1440
    else -> 0
}

// ---------- Labels ----------

internal fun gapLabel(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    val hourText = when (hours) { 0 -> ""; 1 -> "1 hour"; else -> "$hours hours" }
    return when {
        hours == 0 -> "$rest minutes"
        rest == 0 -> hourText
        else -> "$hourText $rest min"
    }
}

/** Short form for goal titles so they fit on one line: "2h 45m", "1h", "45m". */
internal fun gapShort(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "${rest}m"
        rest == 0 -> "${hours}h"
        else -> "${hours}h ${rest}m"
    }
}

internal fun goalNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value).trimEnd('0').trimEnd('.')

internal fun Profile.dailyGoalLabel(goal: DailyGoal, clock: ClockFormat = ClockFormat.HOURS_24): String = when (goal.kind) {
    GoalKind.SPACING -> goal.minutes?.takeIf { it > 0 }?.let { "One ${gapShort(it)} break" } ?: "Take one long break"
    GoalKind.CAP -> goal.cap?.let { cap ->
        when {
            cap <= 0.0 -> if (habit == Habit.ALCOHOL) "No alcohol today" else "No $units today"
            habit == Habit.ALCOHOL -> "${goalNumber(cap)} ${if (cap == 1.0) "unit" else "units"} or fewer today"
            else -> "${goalNumber(cap)} ${if (cap == 1.0) unit else units} or fewer today"
        }
    } ?: "Stay within your daily limit"
    GoalKind.FIRST_USE -> goal.minutes?.let { "First $eventUnit at ${timeLabel(it % 1440, clock)} or later" }
        ?: "A later first $eventUnit"
}

/** What TalkBack reads: the full words, as "2h 45m" is read out letter by letter. */
internal fun Profile.dailyGoalSpoken(goal: DailyGoal, clock: ClockFormat = ClockFormat.HOURS_24): String =
    if (goal.kind == GoalKind.SPACING && goal.minutes != null && goal.minutes > 0)
        "One break of ${gapLabel(goal.minutes)} between $eventUnits"
    else dailyGoalLabel(goal, clock)

// ---------- Weekly goals ----------

internal enum class WeeklyGoalKind { CAP_DAYS, CRAVING, TOOLS }

/** [value] is the progress so far: days within cap, average craving x10, or craving tool uses. */
internal data class WeeklyGoal(val kind: WeeklyGoalKind, val state: GoalState, val value: Int, val target: Int, val rated: Int = 0)

/** Weeks run in sevens from the day tracking started, matching the weekly reports. */
internal fun Profile.weekStart(date: String): String {
    val offset = planDaysBetween(trackingSince, date)
    return shiftDate(trackingSince, Math.floorDiv(offset, 7) * 7)
}

private fun isClosed(day: Day?) = day != null && day.status != DayStatus.OPEN

/** A week is over once its last day has passed and isn't still open after midnight. */
internal fun Tracker.weekOver(weekStart: String, today: String): Boolean {
    val weekEnd = shiftDate(weekStart, 6)
    if (weekEnd >= today) return false
    return weekEnd != shiftDate(today, -1) || isClosed(days[weekEnd]) || days[weekEnd] == null
}

private fun Tracker.averageCraving(dates: List<String>): Pair<Double?, Int> {
    val ratings = dates.mapNotNull { days[it]?.craving }
    return (if (ratings.isEmpty()) null else ratings.average()) to ratings.size
}

/** The craving target: last week's average, so each week asks you to hold or improve on the one before. */
internal fun Tracker.cravingTarget(weekStart: String): Int {
    val previous = (0..6).map { shiftDate(weekStart, it - 7) }
    val (average, rated) = averageCraving(previous)
    if (average == null || rated < MIN_RATED_DAYS) return DEFAULT_CRAVING_TARGET
    return kotlin.math.round(average).toInt().coerceIn(MIN_CRAVING_TARGET, 10)
}

internal fun Tracker.weeklyGoals(weekStart: String, today: String): List<WeeklyGoal> {
    val setup = requireNotNull(profile)
    // Only days from when goals started count, so a week goals arrived in part-way counts from that day.
    val dates = (0..6).map { shiftDate(weekStart, it) }.filter(::goalsApply)
    val over = weekOver(weekStart, today)

    val withinCap = dates.count { date ->
        val day = days[date]
        day != null && day.status == DayStatus.FINISHED &&
            goalsFor(day).first { it.kind == GoalKind.CAP }.state == GoalState.DONE
    }
    val stillOpen = dates.count { date ->
        val status = days[date]?.status
        (status == null || status == DayStatus.OPEN) && date >= shiftDate(today, -1)
    }
    val capState = when {
        withinCap >= WEEKLY_CAP_DAYS -> GoalState.DONE
        over || withinCap + stillOpen < WEEKLY_CAP_DAYS -> GoalState.MISSED
        else -> GoalState.ON_TRACK
    }

    val target = cravingTarget(weekStart)
    val (average, rated) = averageCraving(dates)
    val cravingState = when {
        !over -> GoalState.ON_TRACK
        rated < MIN_RATED_DAYS || average == null -> GoalState.NOT_COUNTED
        average <= target + 1e-9 -> GoalState.DONE
        else -> GoalState.MISSED
    }

    val uses = dates.sumOf { setup.cravingToolUses[it] ?: 0 }
    val toolState = when {
        uses >= WEEKLY_TOOL_USES -> GoalState.DONE
        over -> GoalState.MISSED
        else -> GoalState.ON_TRACK
    }
    return listOf(
        WeeklyGoal(WeeklyGoalKind.CAP_DAYS, capState, withinCap, WEEKLY_CAP_DAYS),
        WeeklyGoal(WeeklyGoalKind.CRAVING, cravingState, average?.let { kotlin.math.round(it * 10).toInt() } ?: 0, target, rated),
        WeeklyGoal(WeeklyGoalKind.TOOLS, toolState, uses, WEEKLY_TOOL_USES)
    )
}

internal fun Profile.weeklyGoalLabel(goal: WeeklyGoal): String = when (goal.kind) {
    WeeklyGoalKind.CAP_DAYS -> if (habit == Habit.ALCOHOL) "Stay within your daily limit on ${goal.target} of 7 days"
        else "Stay within your cap on ${goal.target} of 7 days"
    WeeklyGoalKind.CRAVING -> "Keep your average craving at ${goal.target}/10 or lower"
    WeeklyGoalKind.TOOLS -> "Use a craving tool ${goal.target} times"
}

internal fun weeklyGoalProgress(goal: WeeklyGoal): String = when (goal.kind) {
    WeeklyGoalKind.CAP_DAYS -> "${goal.value} of ${goal.target} days so far"
    WeeklyGoalKind.CRAVING -> if (goal.rated == 0) "Rate your cravings on at least $MIN_RATED_DAYS days"
        else "Average so far ${goalNumber(goal.value / 10.0)}/10 from ${goal.rated} ${if (goal.rated == 1) "day" else "days"}" +
            if (goal.rated < MIN_RATED_DAYS) ". Rate at least $MIN_RATED_DAYS days" else ""
    WeeklyGoalKind.TOOLS -> "${goal.value} of ${goal.target} so far"
}

/** Information only, never ticked: what the plan does this week. */
internal fun Tracker.planReminder(weekStart: String): String? {
    val setup = profile ?: return null
    if (setup.habit == Habit.ALCOHOL) return setup.alcoholGoals?.let {
        if (it.dailyLimit <= 0.0) "Your plan: no alcohol each day." else "Your plan: ${goalNumber(it.dailyLimit)} units or fewer each day."
    }
    val plan = setup.reductionPlan ?: return null
    val weekEnd = shiftDate(weekStart, 6)
    if (weekStart > plan.end) return "You've reached your plan target of ${plan.target} ${setup.units} a day."
    val change = plan.steps.firstOrNull { it.date > weekStart && it.date <= weekEnd }
    return if (change != null) "Plan step: your daily cap changes to ${change.cap} on ${dateLabel(change.date)}."
        else "Plan step: your daily cap stays at ${plan.capOn(weekStart)} ${setup.units} this week."
}

internal fun Tracker.isPerfectWeek(weekStart: String, today: String): Boolean =
    goalsApply(shiftDate(weekStart, 6)) && weeklyGoals(weekStart, today).all { it.state == GoalState.DONE }

internal fun Tracker.perfectWeekCount(today: String): Int {
    val setup = profile ?: return 0
    val last = days.keys.maxOrNull() ?: return 0
    var start = setup.trackingSince
    var count = 0
    while (start <= last) {
        if (isPerfectWeek(start, today)) count++
        start = shiftDate(start, 7)
    }
    return count
}

/** Every weekly goal met so far, across all finished and current weeks. */
internal fun Tracker.weeklyGoalsMet(today: String): Int {
    val setup = profile ?: return 0
    val last = days.keys.maxOrNull() ?: return 0
    var start = setup.trackingSince
    var count = 0
    while (start <= last) {
        if (goalsApply(shiftDate(start, 6))) count += weeklyGoals(start, today).count { it.state == GoalState.DONE }
        start = shiftDate(start, 7)
    }
    return count
}

/** The most Perfect Weeks in a row so far. */
internal fun Tracker.longestPerfectWeekRun(today: String): Int {
    val setup = profile ?: return 0
    val last = days.keys.maxOrNull() ?: return 0
    var start = setup.trackingSince
    var run = 0
    var best = 0
    while (start <= last) {
        run = if (isPerfectWeek(start, today)) run + 1 else 0
        best = maxOf(best, run)
        start = shiftDate(start, 7)
    }
    return best
}

internal fun Profile.withCravingToolUse(date: String): Profile =
    copy(cravingToolUses = cravingToolUses + (date to (cravingToolUses[date] ?: 0) + 1))

// ---------- In-app notices ----------

internal data class GoalNotice(val title: String, val message: String)

/**
 * Every goal that is complete right now, keyed so the app can tell which ones are new.
 * When a day's goals are all met, one "all goals" notice replaces that day's single ones.
 */
internal fun Tracker.completedGoalNotices(calendarDate: String, minute: Int): Map<String, GoalNotice> {
    val setup = profile ?: return emptyMap()
    if (!goalsEnabled) return emptyMap()
    val owner = "${setup.habit.name}:${setup.trackingSince}"
    val notices = linkedMapOf<String, GoalNotice>()
    val recent = shiftDate(calendarDate, -2)
    days.values.filter { it.date >= recent && it.date <= calendarDate }.sortedBy { it.date }.forEach { day ->
        val goals = goalsFor(day, goalNow(day, calendarDate, minute))
        if (goals.allMet()) {
            notices["$owner:${day.date}:ALL"] = GoalNotice("All goals met!", "You met all $DAILY_GOAL_COUNT of today's goals. Brilliant work.")
        } else goals.filter { it.state == GoalState.DONE }.forEach { goal ->
            notices["$owner:${day.date}:${goal.kind}"] = GoalNotice("Goal complete!", setup.dailyGoalLabel(goal, clockFormat))
        }
    }
    val thisWeek = setup.weekStart(calendarDate)
    listOf(shiftDate(thisWeek, -7), thisWeek).filter { it >= setup.trackingSince }.forEach { week ->
        weeklyGoals(week, calendarDate).filter { it.state == GoalState.DONE }.forEach { goal ->
            notices["$owner:week:$week:${goal.kind}"] = GoalNotice("Weekly goal complete!", setup.weeklyGoalLabel(goal))
        }
    }
    return notices
}
