package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

private fun number(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)

private fun duration(minutes: Int): String =
    if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${minutes % 60}m"

private fun Profile.amount(value: Double): String =
    if (habit == Habit.ALCOHOL) alcoholUnitsLabel(value)
    else "${number(value)} ${if (value == 1.0) unit else units}"

@Composable
internal fun DayReview(tracker: Tracker, day: Day, saveDay: (Day) -> Unit, back: () -> Unit) {
    val profile = requireNotNull(tracker.profile)
    val habit = profile.habit
    val context = androidx.compose.ui.platform.LocalContext.current
    val gamesPlayed = remember(context, profile.habitName, habit, day.date, day.pouches) {
        val labels = setOf(profile.habitName) +
            day.pouches?.products.orEmpty().map { it.name } +
            day.pouches?.used.orEmpty().map { it.name }
        CravingGame.entries.mapNotNull { game ->
            val millis = CravingGameStore(context, game).reviewedPlayOn(habit, day.date, labels)
            if (millis > 0) game to millis else null
        }
    }
    // Craving tools used this day: time for the timed tools, water drunk and gum chewed.
    val toolsUsed = remember(context, day.date, gamesPlayed) {
        val labels = setOf(profile.habitName) +
            day.pouches?.products.orEmpty().map { it.name } +
            day.pouches?.used.orEmpty().map { it.name }
        toolUsage(ActivityStore(context).logs(), day.date, day.date, labels)
    }
    // Remembered entries can be added to finished and rough days alike; rough totals grow with them.
    val canAdd = day.status == DayStatus.FINISHED || day.status == DayStatus.ROUGH
    var changing by rememberSaveable(day.date) { mutableStateOf(false) }
    var deleting by rememberSaveable(day.date) { mutableStateOf<Int?>(null) }
    DeleteEntryConfirmation(deleting, dismiss = { deleting = null }) { saveDay(day.deleteEntry(habit, it)) }
    var adding by rememberSaveable(day.date) { mutableStateOf(false) }
    if (adding && canAdd && (habit == Habit.ALCOHOL || habit == Habit.VAPING)) {
        val close = { adding = false }
        BackHandler(onBack = close)
        if (habit == Habit.ALCOHOL) {
            AlcoholToday(tracker, todayDate(), saveDay, craving = {}, reviewDate = day.date, closeReview = close)
        } else {
            VapeToday(tracker, todayDate(), saveDay, craving = {}, reviewDate = day.date, closeReview = close) {}
        }
        return
    }
    if (adding && canAdd) {
        val loggedDay = if (habit == Habit.POUCHES && day.pouches == null) {
            day.copy(pouches = tracker.pouchCheckIn(day.date, day.actual.size))
        } else day
        AddToFinishedDay(loggedDay, habit.unit, dismiss = { adding = false }) { minute, product ->
            saveDay(loggedDay.addToFinishedDay(minute, product))
            adding = false
        }
    }
    val times = when (habit) {
        Habit.ALCOHOL -> day.drinks.map { it.minute }
        Habit.VAPING -> day.vaping?.entries.orEmpty().map { it.start }
        else -> day.actual
    }.sorted()
    val gaps = times.zipWithNext { first, second -> second - first }
    val previous = tracker.days[shiftDate(day.date, -1)]?.takeIf { it.status != DayStatus.OPEN }?.usageTotal
    val total = day.usageTotal
    val metrics = buildList {
        if (total != null) add("Recorded use" to profile.amount(total))
        if (habit != Habit.ALCOHOL && habit != Habit.VAPING && day.status == DayStatus.FINISHED) {
            add("Used / daily cap" to "${day.actual.size}/${day.cap}")
        }
        day.pouches?.let { data ->
            if (day.status == DayStatus.FINISHED) add("Labelled nicotine" to pouchMg(data.used.sumOf { it.mg }))
        }
        day.craving?.let { add("Craving intensity" to "$it/10") }
        if (tracker.goalsEnabled && day.status != DayStatus.OPEN && tracker.goalsApply(day.date)) {
            val goals = tracker.goalsFor(day)
            add("Goals met" to if (goals.all { it.state == GoalState.NOT_COUNTED }) "Not counted"
                else "${goals.met()}/$DAILY_GOAL_COUNT")
        }
        if (total != null && previous != null) {
            val difference = total - previous
            add("Day before" to when {
                difference > 0 -> "${profile.amount(difference)} more"
                difference < 0 -> "${profile.amount(-difference)} less"
                else -> "The same"
            })
        }
        if (total == 0.0) add("Day without use" to "Yes")
        times.firstOrNull()?.let { add("First recorded time" to bedtimeLabel(it, tracker.clockFormat)) }
        times.lastOrNull()?.takeIf { times.size > 1 }?.let { add("Last recorded time" to bedtimeLabel(it, tracker.clockFormat)) }
        if (gaps.isNotEmpty()) {
            add("Time from first to last" to duration(gaps.sum()))
            add("Average gap" to duration(gaps.average().toInt()))
        }
        gaps.maxOrNull()?.let { add("Longest gap" to duration(it)) }
        day.vaping?.let { data ->
            data.puffs?.let { add((if (data.puffsFromCounter) "Puffs (device counter)" else "Estimated puffs") to "$it") }
            data.liquidMl?.let { add("Liquid used" to "${it.strengthInput()} mL") }
            data.withinPlan?.let { add("Stayed within plan" to if (it) "Yes" else "No") }
            if (data.isEstimated) add("Sessions" to "Estimated")
        }
    }
    val subtitle = if (habit == Habit.POUCHES) {
        val products = day.pouches?.used.orEmpty().ifEmpty {
            listOf(day.pouches?.products?.firstOrNull() ?: PouchProduct(profile.product, profile.strength))
        }
        products.distinctBy { it.name to it.mg }.joinToString(" / ") {
            "${it.name} ${number(it.mg)}mg"
        }
    } else profile.habitName
    Screen {
        Header("Daily Review", "${dateLabel(day.date)} - $subtitle")
        if (canAdd) Secondary(if (day.status == DayStatus.ROUGH) "Add a remembered entry" else "Add to finished day") { adding = true }
        Secondary(if (changing) "Hide changes" else "Change this day's total") { changing = !changing }
        if (changing) MissedDayEditor(
            profile, day, "Change ${dateLabel(day.date)}",
            "Choose what happened on this day. You'll see what will be saved before anything changes."
        ) {
            saveDay(it)
            changing = false
        }
        if (day.status == DayStatus.UNLOGGED) Panel {
            Body("This day is unlogged, so it isn't counted in your totals, streaks or savings. " +
                "If you remember what happened, use Change this day's total.")
        }
        StatBoxes(metrics.map { (label, value) -> Stat(label, value) })
        // Trigger and games read better as short text under the boxes.
        val trigger = day.trigger
        if (trigger != null || gamesPlayed.isNotEmpty()) Panel {
            trigger?.let { Body("Main craving trigger · $it") }
            if (gamesPlayed.isNotEmpty()) {
                CenteredHeading("Games played", MaterialTheme.typography.titleMedium)
                gamesPlayed.forEach { (game, millis) ->
                    Body("${game.title} · ${playTimeLabel(millis).removeSuffix(" 0s")}")
                }
            }
        }
        CravingToolsPanel(toolsUsed)
        if (times.isNotEmpty() || day.vaping?.entries?.isNotEmpty() == true) Panel {
            run {
                CenteredHeading("Activity", MaterialTheme.typography.titleMedium)
                if (habit == Habit.ALCOHOL) {
                    day.drinks.withIndex().sortedBy { it.value.minute }.forEach { (index, it) ->
                        Body("${bedtimeLabel(it.minute, tracker.clockFormat)} · ${it.name} · ${alcoholUnitsLabel(it.units)}")
                        PlainAction("Delete entry") { deleting = index }
                    }
                } else if (habit == Habit.VAPING) {
                    day.vaping?.entries?.withIndex()?.sortedBy { it.value.start }?.forEach { (index, entry) ->
                        Body(vapeEntryLabel(entry, tracker.clockFormat))
                        PlainAction("Delete entry") { deleting = index }
                    }
                } else day.actual.withIndex().sortedBy { it.value }.forEach { (index, minute) ->
                    val product = day.pouches?.used?.getOrNull(index)
                    val detail = product?.let { " · ${it.name} · ${pouchMg(it.mg)}" }
                        ?: day.weed?.uses?.getOrNull(index)?.let { " · ${it.label()}" }.orEmpty()
                    Body("${bedtimeLabel(minute, tracker.clockFormat)}$detail")
                    PlainAction("Delete entry") { deleting = index }
                }
            }
        }
        Primary("Done", back)
    }
}

/** A full-width button with an arrow at the end: down when its content is hidden, up when it is showing. */
@Composable
internal fun ExpandButton(label: String, expanded: Boolean, toggle: () -> Unit) {
    Button(
        toggle,
        Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f).spoken(label))
            val tint = LocalContentColor.current
            // a11y: decorative arrow, the button says Expanded or Collapsed
            Canvas(Modifier.size(20.dp)) {
                val stroke = 2.dp.toPx()
                val side = 5.dp.toPx()
                val rise = if (expanded) -2.5.dp.toPx() else 2.5.dp.toPx()
                val tip = Offset(center.x, center.y + rise)
                drawLine(tint, Offset(center.x - side, center.y - rise), tip, stroke, StrokeCap.Round)
                drawLine(tint, tip, Offset(center.x + side, center.y - rise), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun FinishedDayLinks(tracker: Tracker, date: String, today: String, review: ((String) -> Unit)?) {
    if (review == null) return
    val yesterday = shiftDate(today, -1)
    if (tracker.days[date]?.status == DayStatus.FINISHED) {
        Secondary("Add to finished day") { review(date) }
    }
    if (date == today && tracker.days[yesterday]?.status == DayStatus.FINISHED) {
        Secondary("Add to yesterday's log") { review(yesterday) }
    }
}

@Composable
internal fun DeleteEntryConfirmation(index: Int?, dismiss: () -> Unit, delete: (Int) -> Unit) {
    if (index == null) return
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Delete this entry?") },
        text = { Text("Your daily log and totals will update.") },
        confirmButton = { TextButton(onClick = { delete(index); dismiss() }) { Text("Delete entry") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddToFinishedDay(
    day: Day, unit: String, dismiss: () -> Unit,
    save: (Int, PouchProduct?) -> Unit
) {
    val laterDate = shiftDate(day.date, 1)
    val today = todayDate()
    val initial = if (day.date == today) minuteNow() else day.actual.lastOrNull() ?: day.first
    var time by rememberSaveable { mutableStateOf(timeLabel(initial % 1440)) }
    var afterMidnight by rememberSaveable { mutableStateOf(initial >= 1440) }
    var productIndex by rememberSaveable { mutableIntStateOf(0) }
    var error by rememberSaveable { mutableStateOf(false) }
    val products = day.pouches?.products.orEmpty()
    DialogContent("Add to finished day", dismiss) {
        Body("Adding to ${dateLabel(day.date)}")
        TimeFields("Time taken", time) { time = it; error = false }
        if (laterDate <= today) {
            Choice("After midnight (${dateLabel(laterDate)})", afterMidnight) { afterMidnight = !afterMidnight }
        }
        if (products.size > 1) products.forEachIndexed { index, product ->
            Choice("${product.name} · ${pouchMg(product.mg)}", productIndex == index) { productIndex = index }
        }
        if (error) Text("Enter a valid time.", color = MaterialTheme.colorScheme.error)
        DialogSave("Add $unit") {
            val minute = parseTimeField(time)?.takeIf { it in 0..1439 }
            if (minute == null) {
                error = true
            } else {
                save(minute + if (afterMidnight && laterDate <= today) 1440 else 0, products.getOrNull(productIndex))
            }
        }
    }
}

@Composable
internal fun WeeklyReports(tracker: Tracker, today: String) {
    val profile = requireNotNull(tracker.profile)
    val recorded = tracker.days.values.filter { it.date <= today && it.status != DayStatus.OPEN && it.usageTotal != null }
    var selectedWeek by rememberSaveable(profile.habitName, profile.trackingSince) { mutableStateOf<String?>(null) }
    CenteredHeading("Weekly reports", MaterialTheme.typography.titleLarge)
    if (recorded.isEmpty()) {
        Body("Finish a check-in to start your first weekly report.")
        return
    }

    var start = profile.trackingSince
    val weeks = mutableListOf<Pair<String, List<Day>>>()
    val lastRecorded = recorded.maxOf { it.date }
    while (start <= lastRecorded) {
        val end = shiftDate(start, 6)
        val days = recorded.filter { it.date in start..end }.sortedBy { it.date }
        if (days.isNotEmpty()) weeks.add(start to days)
        start = shiftDate(start, 7)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val toolLogs = remember(context) { ActivityStore(context).logs() }
    weeks.asReversed().forEach { (first, days) ->
        val target = shiftDate(first, 6)
        val expanded = (selectedWeek ?: weeks.lastOrNull()?.first) == first
        Panel {
            ExpandButton("Week of ${dateLabel(first)} · ${days.size}/7 recorded", expanded) {
                selectedWeek = if (expanded) "" else first
            }
            if (expanded) {
                Body("${dateLabel(first)} to ${dateLabel(target)}")
            }
        }
        if (expanded) {
            val totals = days.mapNotNull { it.usageTotal }
            val average = totals.average()
            StatBoxes(buildList {
                add(Stat("Starting point", "${profile.amount(profile.dailyBaseline)} a day"))
                add(Stat("This week's average", "${profile.amount(average)} a day"))
                if (profile.dailyBaseline > 0 && average != profile.dailyBaseline) {
                    val percent = kotlin.math.abs((average - profile.dailyBaseline) / profile.dailyBaseline * 100)
                    add(Stat("Compared with your start", "${number(percent)}% ${if (average < profile.dailyBaseline) "lower" else "higher"}"))
                }
                add(Stat("Weekly total", profile.amount(totals.sum())))
                add(Stat("Lowest day", profile.amount(totals.min())))
                add(Stat("Days without use", "${totals.count { it == 0.0 }}"))
                if (profile.habit != Habit.ALCOHOL) {
                    val planned = days.filter { it.status == DayStatus.FINISHED && (it.vaping?.planned != false) }
                    if (planned.isNotEmpty()) add(Stat("Days within cap", "${planned.count(::isOnPlan)}/${planned.size}"))
                }
                if (profile.habit == Habit.POUCHES) {
                    val detailed = days.filter { it.status == DayStatus.FINISHED }.mapNotNull { it.pouches }
                    if (detailed.isNotEmpty()) {
                        val averageMg = detailed.map { checkIn -> checkIn.used.sumOf { it.mg } }.average()
                        add(Stat("Average nicotine a day", pouchMg(averageMg)))
                    }
                }
                days.sortedBy { it.date }.mapNotNull { it.craving }.lastOrNull()?.let { add(Stat("Latest craving", "$it/10")) }
                val savings = (profile.dailyBaseline * totals.size - totals.sum()) * profile.costPerPouch
                if (savings > 0) add(Stat("Potential savings", profile.moneyLabel(savings)))
                if (tracker.goalsEnabled && tracker.goalsApply(target)) {
                    val weekly = tracker.weeklyGoals(first, today)
                    add(Stat("Weekly goals met", "${weekly.count { it.state == GoalState.DONE }}/${weekly.size}"))
                }
            })
            // Craving tools used across the whole week, such as "Water · 15 pints".
            val labels = setOf(profile.habitName) + days.flatMap { day ->
                day.pouches?.products.orEmpty().map { it.name } + day.pouches?.used.orEmpty().map { it.name }
            }
            CravingToolsPanel(remember(toolLogs, first, labels) { toolUsage(toolLogs, first, target, labels) })
            // This week's goals are already at the top of Progress, so only past weeks show them here.
            if (tracker.goalsApply(target) && today !in first..target) WeeklyGoalsPanel(tracker, first, today)
        }
    }
}

