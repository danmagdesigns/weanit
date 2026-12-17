package com.example.weanit

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

private enum class VapeLogMode(val title: String) {
    SESSION("Log a session"), ROUGH("Log a rough total"), WINDOW("Estimate from a time window"),
    COUNTER("Device puff counter"), CHECK_IN("Check in without a count"), LIQUID("Log measured liquid")
}

@Composable
internal fun VapeToday(tracker: Tracker, today: String, saveDay: (Day) -> Unit, craving: () -> Unit,
    reviewDate: String? = null, closeReview: (() -> Unit)? = null, review: ((String) -> Unit)? = null,
    saveSetup: (VapeSetup) -> Unit) {
    val profile = requireNotNull(tracker.profile)
    val setup = profile.vape ?: VapeSetup()
    // Yesterday stays open after midnight until the user finishes it, as for every habit.
    val carried = if (reviewDate == null) tracker.carriedOverDay(today) else null
    var date by rememberSaveable(today) { mutableStateOf(reviewDate ?: carried ?: today) }
    var mode by rememberSaveable(date) { mutableStateOf<VapeLogMode?>(null) }
    var fillingMissed by rememberSaveable(today) { mutableStateOf(false) }
    var editingEntry by rememberSaveable(date) { mutableStateOf<Int?>(null) }
    val plan = profile.reductionPlan
    val stored = tracker.days[date]
    val day = stored ?: Day(date, plan?.capOn(date) ?: 0, 0, 1440, 0, vaping = VapeDay(planned = plan != null && date >= plan.start))
    val data = day.vaping ?: VapeDay()

    fun log(updated: VapeDay, status: DayStatus = when (day.status) {
        DayStatus.FINISHED, DayStatus.ROUGH -> day.status
        else -> DayStatus.OPEN
    }) {
        saveDay(day.copy(vaping = updated, status = status))
        mode = null
        editingEntry = null
    }

    var deleting by rememberSaveable(date) { mutableStateOf<Int?>(null) }
    DeleteEntryConfirmation(deleting, dismiss = { deleting = null }) { index ->
        saveDay(day.deleteEntry(Habit.VAPING, index))
    }

    Screen {
        Header(if (reviewDate == null) "Today" else "Add to finished day", dateLabel(date))
        if (reviewDate == null) {
            Secondary("I've got a craving", craving)
            FinishedDayLinks(tracker, date, today, review)
            if (day.status == DayStatus.OPEN && date >= shiftDate(today, -1)) TodayGoals(tracker, day, today)
        }
        closeReview?.let { Secondary("Back to daily review", it) }
        if (date == carried) CarriedOverPanel(date, data.sessions?.let { "$it sessions" } ?: "this check-in") {
            log(data, DayStatus.FINISHED)
            date = today
        }
        Panel {
            CenteredHeading("Vaping check-in", MaterialTheme.typography.titleLarge)
            Body("A session is one spell of vaping. You can log it once even if you took several puffs.")
            if (reviewDate == null) PlanDateField("Check-in date", date) { if (it in profile.trackingSince..today) date = it }
            if (data.planned) Body("Daily session cap · ${day.cap}")
            else if (plan == null) Body("Log a few normal days, then set up a plan in Progress.")
            else Body("This check-in has no saved session cap.")
            plan?.strengthOn(date)?.let { Body("Planned strength · ${it.strengthInput()} mg/mL") }
            VapeLogSummary(data)
            if (day.status == DayStatus.FINISHED) Body("Check-in complete")
            if (date == today && stored == null) Secondary("Start the Day") { log(data) }
            VapeLogMode.entries.forEach { item ->
                Secondary(item.title) { editingEntry = null; mode = item }
            }
            if (day.status != DayStatus.FINISHED && data.sessions != null) Primary("Finish check-in") {
                log(data, DayStatus.FINISHED)
            }
        }
        if (data.entries.isNotEmpty()) Panel {
            CenteredHeading("Logged sessions", MaterialTheme.typography.titleMedium)
            data.entries.withIndex().sortedBy { it.value.start }.forEach { (index, entry) ->
                Body(vapeEntryLabel(entry, tracker.clockFormat))
                LoggedEntryActions(
                    editTime = {
                        editingEntry = index
                        mode = if (entry.estimated) VapeLogMode.WINDOW else VapeLogMode.SESSION
                    },
                    delete = { deleting = index }
                )
            }
        }
        if (reviewDate == null && day.status == DayStatus.OPEN) DailyWellbeing(day, Habit.VAPING) { saveDay(it) }
        if (reviewDate == null) {
            VapeStockPanel(setup, today, profile, tracker.days, saveSetup)
            VapeGoalsPanel(setup, saveSetup)
            val pending = tracker.pendingDay(carried ?: today)
            if (pending != null) {
                Secondary(if (fillingMissed) "Hide missed day" else "Fill in a missed day (${dateLabel(pending)})") {
                    fillingMissed = !fillingMissed
                }
                if (fillingMissed) key(pending) {
                    MissedDayEditor(
                        profile, tracker.days[pending] ?: Day(pending, plan?.capOn(pending) ?: 0, 0, 1440, 0,
                            vaping = VapeDay(planned = plan != null && pending >= plan.start)),
                        "You didn't finish ${dateLabel(pending)}",
                        "Tell us what happened and the day will be saved and closed.", saveDay
                    )
                }
            }
        }
    }

    mode?.let { selected ->
        val index = editingEntry
        val original = index?.let { data.entries.getOrNull(it) }
        val close = { mode = null; editingEntry = null }
        VapeLogDialog(selected, original, data, setup, date, today, date == carried, close) { entry, updated, finished ->
            if (entry != null) {
                val entries = data.entries.toMutableList()
                if (index == null) entries.add(entry) else entries[index] = entry
                // On a rough day the total includes timed sessions, so a remembered one adds to it.
                val rough = if (index == null && day.status == DayStatus.ROUGH) data.roughSessions?.plus(entry.sessions)
                    else data.roughSessions
                log(data.copy(entries = entries, roughSessions = rough))
            } else if (updated != null) {
                if (finished) log(updated, DayStatus.FINISHED) else log(updated)
            }
        }
    }
}

internal fun vapeEntryLabel(entry: VapeEntry, format: ClockFormat): String {
    val whenLabel = if (entry.estimated) {
        "${bedtimeLabel(entry.start, format)}–${bedtimeLabel(entry.end, format)}"
    } else bedtimeLabel(entry.start, format)
    return ("$whenLabel · ${entry.sessions} ${if (entry.estimated) "estimated sessions" else "session"}" +
        (entry.puffs?.let { " · $it puffs" } ?: "") + (entry.productLabel?.let { " · $it" } ?: ""))
}
 
@Composable
internal fun VapeLogSummary(data: VapeDay) {
    Body(data.sessions?.let { if (data.isEstimated) "$it estimated sessions" else "$it sessions logged" }
        ?: "Session count unknown")
    data.puffs?.let { Body("$it ${if (data.puffsFromCounter) "puffs from device counter" else "estimated puffs"}") }
    data.liquidMl?.let { Body("${it.strengthInput()} mL entered") }
    data.withinPlan?.let { Body(if (it) "Reported staying within the plan" else "Reported going over the plan") }
}

@Composable
private fun VapeLogDialog(
    mode: VapeLogMode, original: VapeEntry?, data: VapeDay, setup: VapeSetup,
    date: String, today: String, carriedOver: Boolean, close: () -> Unit,
    save: (VapeEntry?, VapeDay?, Boolean) -> Unit
) {
    val isWindow = mode == VapeLogMode.WINDOW
    val nextDate = shiftDate(date, 1)
    // New sessions while yesterday is still open default to after midnight; untick for last evening.
    var afterMidnight by rememberSaveable { mutableStateOf(original?.start?.let { it >= 1440 } ?: carriedOver) }
    val overnight = nextDate <= today && afterMidnight
    val offset = if (overnight) 1440 else 0
    val currentDate = date == today || overnight && nextDate == today
    val latest = if (currentDate) minuteNow() else 1439
    var start by rememberSaveable { mutableStateOf(timeLabel(original?.start?.rem(1440) ?: if (isWindow) (latest - 30).coerceAtLeast(0) else latest)) }
    var end by rememberSaveable { mutableStateOf(timeLabel(original?.end?.let { if (it - offset == 1440) 1440 else it % 1440 } ?: latest)) }
    var interval by rememberSaveable { mutableStateOf("5") }
    var sessions by rememberSaveable { mutableStateOf(original?.sessions?.toString() ?: data.roughSessions?.takeIf { mode == VapeLogMode.ROUGH }?.toString().orEmpty()) }
    var puffs by rememberSaveable { mutableStateOf(
        original?.puffs?.let { if (original.estimated) (it / original.sessions.coerceAtLeast(1)).toString() else it.toString() }
            ?: if (mode == VapeLogMode.ROUGH && data.roughSessions == null || isWindow && original == null) setup.typicalPuffs?.toString().orEmpty()
            else if (mode == VapeLogMode.ROUGH) data.roughPuffs?.let { (it / (data.roughSessions ?: 1).coerceAtLeast(1)).toString() }.orEmpty()
            else ""
    ) }
    var counter by rememberSaveable { mutableStateOf(original?.fromCounter == true) }
    var before by rememberSaveable { mutableStateOf("") }
    var after by rememberSaveable { mutableStateOf(
        if (mode == VapeLogMode.COUNTER) data.counterPuffs?.toString().orEmpty() else ""
    ) }
    var liquid by rememberSaveable { mutableStateOf(data.liquidMl?.strengthInput().orEmpty()) }
    var within by rememberSaveable { mutableStateOf(data.withinPlan) }
    var error by rememberSaveable { mutableStateOf("") }
    val first = parseTimeField(start)
    val last = parseTimeField(end)
    val estimated = if (first != null && last != null) interval.toIntOrNull()?.let { estimatedVapeSessions(first, last, it) } else null
    val count = sessions.trim().toIntOrNull() ?: estimated.takeIf { isWindow && sessions.isBlank() }
    val puffCount = puffs.trim().toIntOrNull()?.takeIf { it >= 0 }
    val counterEnd = after.trim().toLongOrNull()?.takeIf { it >= 0 }
    val counterStart = before.trim().toLongOrNull()?.takeIf { it >= 0 }
    val difference = if (counter || before.isNotBlank()) {
        if (counterEnd != null && counterStart != null && counterEnd >= counterStart) counterEnd - counterStart else null
    } else counterEnd

    DialogContent(mode.title, close) {
        when (mode) {
            VapeLogMode.SESSION, VapeLogMode.WINDOW -> {
                if (data.roughSessions != null) Body("A whole-day estimate is saved. Clear it if you want individual entries to drive the daily total.")
                if (nextDate <= today) Choice("After midnight (${dateLabel(nextDate)})", afterMidnight) {
                    afterMidnight = !afterMidnight
                }
                TimeFields(if (isWindow) "Window start" else "Session time", start) { start = it }
                if (isWindow) {
                    TimeFields("Window end", end, allowMidnight = date < today) { end = it }
                    Field("Minutes between occasions", interval) { interval = it; sessions = "" }
                    estimated?.let { Body("About $it occasions in this window") }
                    Field("Override estimated sessions (optional)", sessions) { sessions = it }
                } else Choice("Use device counter readings", counter) { counter = !counter; after = "" }
                if (!isWindow && counter) {
                    original?.puffs?.takeIf { original.fromCounter }?.let { Body("Saved device count · $it puffs. Leave readings blank to keep it.") }
                    Field("Counter at start", before) { before = it }
                    Field("Counter at end", after) { after = it }
                } else Field(if (isWindow) "Average puffs per session (optional)" else "Estimated puffs (optional)", puffs) { puffs = it }
            }
            VapeLogMode.ROUGH -> {
                Body("Enter the total for the whole day. It replaces the combined count from individual entries.")
                Field("Total sessions", sessions) { sessions = it }
                Field("Average puffs per session (optional)", puffs) { puffs = it }
                if (count != null && puffCount != null) Body("Estimated puffs · ${count.toLong() * puffCount}")
                if (data.roughSessions != null) PlainAction("Clear whole-day estimate") {
                    save(null, data.copy(roughSessions = null, roughPuffs = null), false)
                }
            }
            VapeLogMode.COUNTER -> {
                Body("Use readings from the same device without a reset, or enter just the difference. This replaces other puff estimates for the day.")
                Field("Counter at start (optional)", before) { before = it }
                Field("Counter at end or puff total", after) { after = it }
                if (data.counterPuffs != null) PlainAction("Clear counter total") { save(null, data.copy(counterPuffs = null), false) }
            }
            VapeLogMode.LIQUID -> Field("Measured liquid used (mL)", liquid) { liquid = it }
            VapeLogMode.CHECK_IN -> {
                Body("You can finish a check-in without estimating a count. Any sessions already logged stay in your record.")
                Choice("Stayed within my plan", within == true) { within = true }
                Choice("Went over my plan", within == false) { within = false }
                Choice("Unsure", within == null) { within = null }
            }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        DialogSave(if (mode == VapeLogMode.CHECK_IN) "Finish check-in" else "Save") {
            error = "Check the amounts or times before saving."
            when (mode) {
                VapeLogMode.SESSION, VapeLogMode.WINDOW -> {
                    val n = if (isWindow) count else 1
                    val finish = if (isWindow) last else first?.plus(1)
                    val puffTotal = if (!isWindow && counter) {
                        if (before.isBlank() && after.isBlank()) original?.puffs?.takeIf { original.fromCounter }
                        else difference
                    } else puffCount?.let { it.toLong() * (n ?: 1) }
                    if (first != null && first <= latest && finish != null && finish > first &&
                        (!isWindow || finish <= if (currentDate) latest else 1440) &&
                        n != null && n in 1..9999 && (!(counter || puffs.isNotBlank()) || puffTotal != null)) {
                        val entry = VapeEntry(first + offset, finish + offset, n, puffTotal, original?.productLabel ?: setup.product?.label, isWindow, counter, original?.productIndex ?: setup.selected)
                        if (data.entries.any { it !== original && it.overlaps(entry) }) {
                            error = "This overlaps another entry. Edit that entry or choose a different time."
                        } else save(entry, null, false)
                    }
                }
                VapeLogMode.ROUGH -> if (count != null && count in 0..9999 && (puffs.isBlank() || puffCount != null)) {
                    save(null, data.copy(roughSessions = count, roughPuffs = puffCount?.let { count.toLong() * it }), false)
                }
                VapeLogMode.COUNTER -> if (difference != null) save(null, data.copy(counterPuffs = difference), false)
                    else error = "Use two readings from the same counter without a reset, or enter the difference."
                VapeLogMode.LIQUID -> liquid.amount()?.let { save(null, data.copy(liquidMl = it), false) }
                VapeLogMode.CHECK_IN -> save(null, data.copy(withinPlan = within), true)
            }
        }
    }
}
