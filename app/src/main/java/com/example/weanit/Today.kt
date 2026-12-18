package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun Today(
    tracker: Tracker, calendarDate: String, save: (Day) -> Unit, craving: () -> Unit,
    now: () -> Int = ::minuteNow,
    saveTobacco: ((TobaccoSetup) -> Unit)? = null,
    review: ((String) -> Unit)? = null,
    saveWeed: ((WeedSetup) -> Unit)? = null,
    addTobacco: (() -> Unit)? = null
) {
    val profile = requireNotNull(tracker.profile)
    val clockFormat = tracker.clockFormat
    val habit = profile.habit
    val yesterday = shiftDate(calendarDate, -1)
    val previous = tracker.days[yesterday]
    // Yesterday stays open until the user finishes it or starts today, so after-midnight use counts there.
    val overnight = habit in lateNightHabits && tracker.carriedOverDay(calendarDate) != null
    val date = if (overnight) yesterday else calendarDate
    val dayNow = { now() + if (overnight) 1440 else 0 }
    val savedDay = tracker.days[date]
    val weedSetup = profile.weed.takeIf { habit == Habit.WEED }
    val day = if (habit == Habit.POUCHES && savedDay != null && savedDay.pouches == null) {
        savedDay.copy(pouches = tracker.pouchCheckIn(date, savedDay.actual.size))
            .let { if (it.status == DayStatus.OPEN && !it.manual) it.plan(from = dayNow()) else it }
    } else if (weedSetup != null && savedDay != null && savedDay.weed == null) {
        // A day started before weed tracking was set up: earlier uses are kept as "method not recorded".
        savedDay.copy(weed = WeedDay(List(savedDay.actual.size) { WeedUse(null) }))
    } else savedDay
    val pouchData = day?.pouches
    fun actualMinute(minute: Int): Int = if (overnight) carriedOverMinute(minute, now()) else minute
    // Suggested times can run past midnight, so a time earlier than the day's first time means after midnight.
    fun suggestionMinute(minute: Int): Int =
        if (minute < requireNotNull(day).first) minute + 1440 else minute
    fun startDay(first: Int): Day = newDay(date, cap = tracker.suggestedCap(date), profile, first)
        .copy(pouches = if (habit == Habit.POUCHES) tracker.pouchCheckIn(date) else null,
            weed = if (weedSetup != null) WeedDay(emptyList()) else null)
    val pending = tracker.pendingDay(date)
    var showCatchUp by rememberSaveable { mutableStateOf(false) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(-1) }
    var productIndex by rememberSaveable(date) { mutableIntStateOf(0) }
    val cap = tracker.suggestedCap(date)
    val products = pouchData?.products ?: if (habit == Habit.POUCHES) tracker.pouchCheckIn(date).products else emptyList()
    val product = products.getOrNull(productIndex) ?: products.firstOrNull()

    // Weed: the method and amount for the next log. Null means "same as last time".
    var weedMethod by rememberSaveable(date) { mutableStateOf<WeedMethod?>(null) }
    var weedAmount by rememberSaveable(date) { mutableStateOf<String?>(null) }
    var weedInvalid by rememberSaveable(date) { mutableStateOf(false) }
    val lastWeed = if (weedSetup != null) lastWeedUse(tracker.days.values) else null
    val chosenWeedMethod = weedSetup?.let { weedMethodFor(weedMethod, lastWeed, it) }
    val weedAmountText = chosenWeedMethod?.let { weedAmountFor(weedAmount, it, tracker.days.values) }.orEmpty()
    fun weedUse(): WeedUse? = weedSetup?.let { setup -> chosenWeedMethod?.let { weedUseFor(setup, it, weedAmountText) } }
    /** False, and shows an error, when weed tracking is on and the amount typed can't be read. */
    fun weedReady(): Boolean {
        if (weedSetup == null) return true
        weedInvalid = weedUse() == null
        return !weedInvalid
    }
    @Composable
    fun WeedChoices() {
        if (weedSetup != null && chosenWeedMethod != null) WeedUsePicker(
            weedSetup, lastWeed?.takeIf { weedMethod == null && weedAmount == null }, chosenWeedMethod,
            weedAmountText, weedInvalid,
            chooseMethod = { weedMethod = it; weedAmount = null; weedInvalid = false },
            changeAmount = { weedAmount = it; weedInvalid = false }
        )
    }

    var deleting by rememberSaveable(date) { mutableStateOf<Int?>(null) }
    DeleteEntryConfirmation(deleting, dismiss = { deleting = null }) { index ->
        day?.let { save(it.deleteEntry(habit, index, dayNow())) }
    }
    Screen {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Today", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(5.dp))
                Body(dateLabel(date))
            }
        }
        Secondary("I've got a craving", craving)
        // Before the day is started, goals preview the plan for today.
        if (day == null || day.status == DayStatus.OPEN) {
            TodayGoals(tracker, day ?: newDay(date, cap, profile, profile.first), calendarDate)
        }
        if (review != null && date == calendarDate && previous?.status == DayStatus.FINISHED) {
            Secondary("Add to yesterday's log") { review(yesterday) }
        }
        profile.reductionPlan?.strengthOn(date)?.let { mg ->
            Panel {
                CenteredHeading("Planned pouch strength", MaterialTheme.typography.titleMedium)
                Body("${pouchMg(mg)} per pouch for ${dateLabel(date)}. Your log uses the strength of the product you record.")
            }
        }
        if (overnight && day != null) CarriedOverPanel(date, "${day.actual.size} logged. Remaining suggestions won't count as use") {
            save(day.finish())
        }
        if (habit == Habit.CIGARETTES && saveTobacco != null) TobaccoStock(tracker) { prompt = "tobaccoStock" }
        if (weedSetup != null && saveWeed != null) {
            WeedTodayPanel(tracker, weedSetup, day, calendarDate, saveWeed, addTobacco)
        } else if (habit == Habit.WEED && saveWeed != null) Panel {
            CenteredHeading("Track how you use weed", MaterialTheme.typography.titleMedium)
            Body("Record how you use it, how much, what you have left and what you spend.")
            Secondary("Set up weed tracking") { prompt = "weedSetup" }
        }
        when {
            day == null -> {
                Panel {
                    CenteredHeading(if (profile.name.isEmpty()) "Ready for today?" else "Ready for today, ${profile.name}?",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Body("Daily cap $cap · Bedtime ${bedtimeLabel(profile.bedtime, clockFormat)}")
                    Body("Your cap is the maximum. Use fewer ${profile.units} whenever you can.")
                    Primary("Start the Day") { prompt = "start" }
                    Secondary("Show today's schedule") {
                        val first = maxOf(profile.first, now())
                        save(startDay(first).plan())
                    }
                }
                Secondary("I’ve got a craving", craving)
            }
            else -> {
                val setTarget: (Int) -> Unit = { target ->
                    val keep = if (day.manual) day.slots else day.slots.filter { it.type != SlotType.FLEXIBLE }
                    save(day.copy(cap = target).plan(keep, dayNow()))
                }
                if (pouchData != null) {
                    PouchSummary(day, pouchData, clockFormat, { prompt = "plan" }, { prompt = "stock" }, setTarget)
                } else HabitDaySummary(day, profile, clockFormat, setTarget)
                if (day.status == DayStatus.OPEN && pouchData == null) {
                    Primary("Log use") { selected = -1; prompt = "log" }
                    Secondary("I’ve got a craving", craving)
                    Secondary("Edit today’s plan") { prompt = "plan" }
                }
                CenteredHeading(if (day.status != DayStatus.OPEN) "Actual use"
                    else if (pouchData != null) "Adaptive checklist"
                    else "${profile.unit.replaceFirstChar { it.uppercase() }} checklist", MaterialTheme.typography.titleLarge)
                val shownSlots = if (day.status == DayStatus.OPEN) day.slots else emptyList()
                val rows = (day.actual.mapIndexed { i, minute -> minute to -(i + 1) } +
                    shownSlots.mapIndexed { i, slot -> slot.minute to i })
                    .sortedBy { it.first }
                if (rows.isEmpty() && (pouchData == null || day.status != DayStatus.OPEN || day.cap == 0)) Body(if (day.status == DayStatus.OPEN) "No ${profile.units} scheduled or logged." else "No ${profile.units} logged.")
                rows.forEachIndexed { position, (minute, index) ->
                    val slot = shownSlots.getOrNull(index)
                    Panel {
                        // TalkBack reads the number, time and status as one item, e.g. "2. 14:30. Suggested, locked".
                        val spokenStatus = when (slot?.type) {
                            null -> "Taken"
                            SlotType.SKIPPED -> "Skipped"
                            SlotType.LOCKED -> "Suggested, locked"
                            SlotType.FLEXIBLE -> "Suggested"
                        }
                        Row(
                            Modifier.fillMaxWidth().clearAndSetSemantics {
                                contentDescription = "${position + 1}. ${bedtimeLabel(minute, clockFormat)}. $spokenStatus"
                            },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.extraLarge,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ) {
                                    Box(
                                        Modifier.defaultMinSize(minWidth = 28.dp, minHeight = 28.dp)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text((position + 1).toString(), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                Text(bedtimeLabel(minute, clockFormat), style = MaterialTheme.typography.titleMedium)
                            }
                            Body(when (slot?.type) {
                                null -> "Taken"
                                SlotType.SKIPPED -> "Skipped"
                                SlotType.LOCKED -> "Suggested · Locked"
                                SlotType.FLEXIBLE -> "Suggested"
                            })
                        }
                        if (slot != null && slot.type != SlotType.SKIPPED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PlainAction(if (pouchData == null) "Log use" else "Mark taken") { selected = index; prompt = "log" }
                                PlainAction("Edit slot") { selected = index; prompt = "move" }
                                PlainAction("Skip") { save(day.skip(index, dayNow())) }
                            }
                        } else if (index < 0) {
                            val used = pouchData?.used?.getOrNull(-index - 1)
                            val weedEntry = day.weed?.uses?.getOrNull(-index - 1)
                            Body(when {
                                used != null -> "Actual time · ${used.name} · ${pouchMg(used.mg)}"
                                weedEntry != null -> "Actual time · ${weedEntry.label()}"
                                else -> "Actual time"
                            })
                            LoggedEntryActions(
                                editTime = {
                                    selected = -index - 1
                                    prompt = "editActual"
                                }.takeIf { day.status == DayStatus.OPEN },
                                delete = { deleting = -index - 1 }
                            )
                        }
                    }
                }
                if (day.status == DayStatus.OPEN && pouchData != null) {
                    repeat((day.cap - rows.size).coerceAtLeast(0)) { missing ->
                        Panel {
                            Body("Checkpoint ${rows.size + missing + 1}")
                            Text(if (day.manual) "No time set" else "Skip if too late",
                                style = MaterialTheme.typography.titleMedium)
                            Body(if (day.manual) "Set a time in Edit today's plan."
                                else "No time fits at your chosen spacing.")
                        }
                    }
                    Secondary("+ Add extra pouch") { selected = -1; prompt = "log" }
                    Body("Actual times update later suggestions. Skip any checkpoint you don’t need.")
                }
                if (day.status == DayStatus.OPEN) DailyWellbeing(day, habit) { save(it) }
                if (day.status == DayStatus.OPEN) Secondary("Finish Day") { prompt = "finish" }
                if (day.status == DayStatus.FINISHED) {
                    if (review != null) Secondary("Add to finished day") { review(day.date) }
                    Secondary("Reopen Day") { save(day.reopen()) }
                }
            }
        }
        if (pending != null) {
            Secondary(if (showCatchUp) "Hide missed day" else "Fill in a missed day (${dateLabel(pending)})") {
                showCatchUp = !showCatchUp
            }
            if (showCatchUp) key(pending) {
                MissedDayEditor(
                    profile, tracker.days[pending] ?: newDay(pending, profile.baseline, profile, profile.first),
                    "You didn't finish ${dateLabel(pending)}",
                    "Tell us what happened and the day will be saved and closed.", save
                )
            }
        }
    }

    val dismiss = {
        prompt = ""
        weedMethod = null
        weedAmount = null
        weedInvalid = false
    }
    when (prompt) {
        "weedSetup" -> if (saveWeed != null) WeedSetupDialog(null, dismiss) {
            saveWeed(it)
            dismiss()
        }
        "tobaccoStock" -> if (saveTobacco != null) TobaccoStockDialog(tracker, dismiss) {
            saveTobacco(it)
            dismiss()
        }
        "start" -> DialogContent("Had your first ${profile.unit} today?", dismiss) {
            if (products.size > 1) products.forEachIndexed { index, item ->
                Choice("${item.name} · ${pouchMg(item.mg)}", item == product) { productIndex = index }
            }
            WeedChoices()
            Primary("Yes, log it now") {
                if (!weedReady()) return@Primary
                val minute = now()
                save(startDay(minute).log(minute, from = minute, product = product, use = weedUse()))
                dismiss()
            }
            Secondary("Yes, enter the actual time") { if (weedReady()) prompt = "firstActual" }
            Secondary("Not yet") {
                if (cap == 0) {
                    save(startDay(now()))
                    dismiss()
                } else prompt = "firstPlan"
            }
        }
        "firstPlan" -> FirstPlanDialog(profile, now(), dismiss) { minute ->
            save(startDay(minute).plan())
            dismiss()
        }
        "firstActual" -> TimeDialog(
            "First ${profile.unit} time", now(), dismiss, "Log first ${profile.unit}",
            validate = { minute -> if (minute > now()) "Enter a time that has already passed." else null }
        ) { minute ->
            save(startDay(minute).log(minute, from = now(), product = product, use = weedUse()))
            dismiss()
        }
        "log" -> if (day != null) {
            val over = day.actual.size >= day.cap
            DialogContent(if (pouchData != null) "Log pouch" else "Log use", dismiss) {
                if (pouchData != null && pouchData.products.size > 1) {
                    pouchData.products.forEachIndexed { index, item ->
                        Choice("${item.name} · ${pouchMg(item.mg)}", item == product) { productIndex = index }
                    }
                }
                WeedChoices()
                if (over) Body("Your cap is ${day.cap}. Logging this ${profile.unit} keeps your record accurate.")
                Primary(if (over) "Log above cap now" else "Now") {
                    if (!weedReady()) return@Primary
                    save(day.log(dayNow(), selected.takeIf { it >= 0 }, dayNow(), product, weedUse()))
                    dismiss()
                }
                Secondary("Enter actual time") { if (weedReady()) prompt = "logTime" }
            }
        }
        "logTime" -> if (day != null) TimeDialog(
            "Actual ${profile.unit} time", minOf(day.slots.getOrNull(selected)?.minute ?: dayNow(), dayNow()),
            dismiss, if (day.actual.size >= day.cap) "Log above cap" else "Log use",
            validate = { if (actualMinute(it) > dayNow()) "Enter a time that has already passed." else null }
        ) {
            save(day.log(actualMinute(it), selected.takeIf { index -> index >= 0 }, dayNow(), product, weedUse()))
            dismiss()
        }
        "editActual" -> if (day != null) TimeDialog(
            "Edit actual time", day.actual[selected], dismiss, "Save actual time",
            validate = { if (actualMinute(it) > dayNow()) "Enter a time that has already passed." else null }
        ) { minute ->
            save(day.editActual(selected, actualMinute(minute), dayNow()))
            dismiss()
        }
        "move" -> if (day != null) {
            val slot = day.slots.getOrNull(selected)
            if (slot != null) TimeDialog(
                "Edit slot time", slot.minute, dismiss, "Save time",
                validate = { time ->
                    val minute = suggestionMinute(time)
                    when {
                        minute < dayNow() -> "Choose now or a later time today."
                        day.slots.withIndex().any { it.index != selected && it.value.minute == minute && (day.manual || it.value.type != SlotType.FLEXIBLE) } ->
                            "There’s already a fixed or skipped slot at this time."
                        else -> null
                    }
                }
            ) { save(day.move(selected, suggestionMinute(it), dayNow())); dismiss() }
        }
        "plan" -> if (day != null) PlanDialog(day, profile.first, profile, dismiss, dayNow) { save(it); dismiss() }
        "stock" -> if (day != null && pouchData != null) PouchStockDialog(pouchData, dismiss) {
            save(day.copy(pouches = it))
            dismiss()
        }
        "finish" -> if (day != null) DialogContent("Finish Day", dismiss) {
            Body("Save ${day.actual.size} logged today. Remaining suggestions won’t count as use.")
            Primary("Finish Day") { save(day.finish()); dismiss() }
        }
    }
}

/**
 * Shown on every habit's Today screen while yesterday is still open after midnight. A day only ends when the
 * user finishes it here or with Finish Day / Finish check-in. [summary] describes what will be saved.
 */
@Composable
internal fun CarriedOverPanel(date: String, summary: String, finish: () -> Unit) {
    var confirming by rememberSaveable(date) { mutableStateOf(false) }
    Panel {
        CenteredHeading("Still on ${dateLabel(date)}", MaterialTheme.typography.titleMedium)
        Body("It's past midnight, so this is still your day from ${dateLabel(date)}. Anything you log now counts " +
            "towards it. When you're ready for a new day, finish this one and start today.")
        Primary("Finish ${dateLabel(date)} and start today") { confirming = true }
    }
    if (confirming) DialogContent("Finish ${dateLabel(date)}?", { confirming = false }) {
        Body("Save $summary on ${dateLabel(date)}. Then you can start today, and you'll see a review of " +
            "${dateLabel(date)} when you do.")
        Primary("Finish and start today") {
            confirming = false
            finish()
        }
    }
}

/** Habits that use this Today screen. Alcohol and vaping have their own after-midnight handling. */
private val lateNightHabits = setOf(Habit.POUCHES, Habit.CIGARETTES, Habit.WEED)

private fun newDay(date: String, cap: Int, profile: Profile, first: Int): Day {
    val spacing = ((minOf(profile.bedtime, 1440) - profile.first) / cap.coerceAtLeast(1)).coerceIn(15, 180)
    return Day(date, cap, spacing, profile.bedtime, first)
}

@Composable
private fun PlanDialog(day: Day, usualFirst: Int, profile: Profile, dismiss: () -> Unit, now: () -> Int, save: (Day) -> Unit) {
    var cap by rememberSaveable { mutableStateOf(day.cap.toString()) }
    var spacing by rememberSaveable { mutableStateOf(day.spacing.toString()) }
    var first by rememberSaveable { mutableStateOf(timeLabel(day.first % 1440)) }
    var end by rememberSaveable { mutableStateOf(timeLabel(if (day.bedtime > 1440) day.bedtime - 1440 else day.bedtime)) }
    var manual by rememberSaveable { mutableStateOf(day.manual) }
    var times by rememberSaveable {
        mutableStateOf(ArrayList(day.slots.filter { it.type != SlotType.SKIPPED }.map { timeLabel(it.minute % 1440) }))
    }
    var error by rememberSaveable { mutableStateOf("") }
    DialogContent("Edit today’s plan", dismiss) {
        Field("Daily cap", cap) { cap = it }
        if (day.pouches != null) TimeFields("First suggested time", first) { first = it }
        Field("Spacing (minutes)", spacing) { spacing = it }
        TimeFields("Bedtime", end, allowMidnight = true) { end = it }
        Choice("Automatic suggestions", !manual) { manual = false }
        Choice("Fully manual plan", manual) { manual = true }
        if (manual) {
            times.forEachIndexed { index, time ->
                TimeFields("Planned time ${index + 1}", time) { updated ->
                    times = ArrayList(times).apply { this[index] = updated }
                }
                PlainAction("Remove ${profile.unit} time ${index + 1}") {
                    times = ArrayList(times).apply { removeAt(index) }
                }
            }
            Secondary("Add ${profile.unit} time") {
                times = ArrayList(times).apply { add(timeLabel(now() % 1440)) }
            }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        DialogSave("Save plan") {
            val maximum = cap.trim().toIntOrNull()
            val interval = spacing.trim().toIntOrNull()
            val bedtime = parseTimeField(end)?.let { bedtimeMinute(it, usualFirst) }
            val firstMinute = parseTimeField(first)?.takeIf { it < 1440 }
            val parsed = if (manual) times.map { value ->
                parseTimeField(value)?.let { minute ->
                    if (firstMinute != null && bedtime != null &&
                        minute < firstMinute && minute <= bedtime - 1440) minute + 1440 else minute
                }
            } else emptyList()
            val skipped = day.slots.filter { it.type == SlotType.SKIPPED }
            val fixed = day.slots.filter { it.type == SlotType.LOCKED }.takeIf { !day.manual } ?: emptyList()
            error = when {
                maximum == null || maximum !in 0..200 -> "Enter a cap between 0 and 200."
                interval == null || interval !in 1..1440 -> "Enter spacing between 1 and 1440 minutes."
                bedtime == null -> "Choose a valid bedtime."
                firstMinute == null -> "Choose a valid first suggested time."
                parsed.any { it == null || it > bedtime || it == 1440 } -> "Enter valid times at or before bedtime."
                parsed.distinct().size != parsed.size -> "Each manual suggestion needs a different time."
                parsed.any { minute -> skipped.any { it.minute == minute } } -> "Choose times that aren’t already skipped."
                manual && parsed.size > (maximum - day.actual.size - skipped.size).coerceAtLeast(0) ->
                    "There are too many suggestions for today’s remaining cap."
                !manual && fixed.size > (maximum - day.actual.size - skipped.size).coerceAtLeast(0) ->
                    "Unlock a time before lowering the cap."
                else -> ""
            }
            if (error.isEmpty()) {
                val keep = if (manual) parsed.filterNotNull().map { minute ->
                    day.slots.find { it.minute == minute && it.type == SlotType.LOCKED } ?: Slot(minute)
                } else fixed
                save(day.copy(cap = requireNotNull(maximum), spacing = requireNotNull(interval),
                    bedtime = requireNotNull(bedtime), first = requireNotNull(firstMinute), manual = manual).plan(skipped + keep, now()))
            }
        }
    }
}

/** The quick choices for when today's first use is likely, in minutes from now. */
private val FIRST_PLAN_DELAYS = listOf(30, 60, 120)

/**
 * Asked when the day starts before the first use. Instead of a bare time picker, it offers plain
 * choices (not sure, in 30 minutes, at my usual time...) and explains what the time is for.
 * The chosen time only sets where today's suggested times begin; it can be changed in Edit today's plan.
 */
@Composable
private fun FirstPlanDialog(profile: Profile, now: Int, dismiss: () -> Unit, start: (Int) -> Unit) {
    val clock = LocalClockFormat.current
    // -1 means "Pick a time"; otherwise the minute of the day the plan starts from.
    val options = buildList {
        add("Not sure yet" to now)
        if (profile.first > now) add("At my usual time · ${timeLabel(profile.first, clock)}" to profile.first)
        FIRST_PLAN_DELAYS.filter { now + it < 1440 }.forEach { delay ->
            add("${if (delay < 60) "In $delay minutes" else if (delay == 60) "In 1 hour" else "In ${delay / 60} hours"} · ${timeLabel(now + delay, clock)}" to now + delay)
        }
        add("Pick a time" to -1)
    }
    var choice by rememberSaveable { mutableIntStateOf(0) }
    var time by rememberSaveable { mutableStateOf(timeLabel(maxOf(profile.first, now) % 1440)) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    DialogContent("When will you have your first ${profile.unit}?", dismiss) {
        Body("Wean It spaces out today's suggested times from here. You can change it later in Edit today's plan.")
        options.forEachIndexed { index, (label, _) ->
            Choice(label, choice == index) { choice = index; error = null }
        }
        if (options.getOrNull(choice)?.second == -1) {
            TimeFields("Time", time) { time = it; error = null }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        DialogSave("Save and start day") {
            val picked = options.getOrNull(choice)?.second ?: now
            val minute = if (picked >= 0) picked else parseTimeField(time)?.takeIf { it < 1440 }
            error = when {
                minute == null -> "Enter minutes from 00 to 59."
                minute < now -> "Choose now or a later time today."
                else -> null
            }
            if (error == null && minute != null) start(minute)
        }
    }
}

@Composable
private fun TimeDialog(
    title: String, initial: Int, dismiss: () -> Unit, label: String,
    validate: (Int) -> String?, accept: (Int) -> Unit
) {
    var time by rememberSaveable { mutableStateOf(timeLabel(initial % 1440)) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    DialogContent(title, dismiss) {
        TimeFields("Time", time) { time = it; error = null }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        DialogSave(label) {
            val minute = parseTimeField(time)?.takeIf { it < 1440 }
            error = if (minute == null) "Enter minutes from 00 to 59." else validate(minute)
            if (error == null && minute != null) accept(minute)
        }
    }
}

/**
 * Holds a dialog's save button. A save placed in the scrolling content could end up below the
 * fold (several time pickers, large text, or the keyboard open), so it was easy to miss.
 * [DialogSave] puts it here instead, pinned at the bottom of the dialog next to Cancel.
 */
private class DialogSaveSlot {
    var label by mutableStateOf<String?>(null)
    // A plain field, not state: it is refreshed every recomposition and must not trigger one.
    var action: () -> Unit = {}
}

private val LocalDialogSave = compositionLocalOf<DialogSaveSlot?> { null }

/** A save button that always stays visible at the bottom of a [DialogContent]. Elsewhere it is a normal button. */
@Composable
internal fun DialogSave(label: String, action: () -> Unit) {
    val slot = LocalDialogSave.current
    if (slot == null) {
        Primary(label, action)
        return
    }
    SideEffect {
        slot.label = label
        slot.action = action
    }
    DisposableEffect(slot) { onDispose { slot.label = null } }
}

@Composable
internal fun DialogContent(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val save = remember { DialogSaveSlot() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { CenteredHeading(title) },
        text = {
            CompositionLocalProvider(LocalDialogSave provides save) {
                Column(
                    Modifier.verticalDialogScroll(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
            }
        },
        confirmButton = {
            val label = save.label
            if (label != null) Button({ save.action() }) { Text(label, Modifier.spoken(label)) }
            else PlainAction("Cancel", dismiss)
        },
        dismissButton = { if (save.label != null) PlainAction("Cancel", dismiss) },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun Modifier.verticalDialogScroll(): Modifier =
    heightIn(max = 440.dp).verticalScroll(rememberScrollState())

@Composable
internal fun LoggedEntryActions(editTime: (() -> Unit)?, delete: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        editTime?.let { PlainAction("Edit time", it) }
        PlainAction("Delete entry", delete)
    }
}

@Composable
internal fun PlainAction(label: String, action: () -> Unit) {
    Button(action, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Text(label)
    }
}

