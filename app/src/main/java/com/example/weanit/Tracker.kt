package com.example.weanit

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

internal enum class Goal(val label: String) { CUT_DOWN("Cut down"), QUIT("Gradually quit") }
internal enum class Appearance(val label: String) { LIGHT("Light"), DARK("Dark"), DEVICE("Use device setting") }
internal enum class ClockFormat(val label: String) { HOURS_24("24-hour"), HOURS_12("12-hour (AM/PM)") }
internal enum class DayStatus { OPEN, FINISHED, ROUGH, UNLOGGED }
internal enum class SlotType { FLEXIBLE, LOCKED, SKIPPED }
internal enum class Habit(val label: String, val unit: String, val units: String) {
    POUCHES("Nicotine Pouches / Snus", "pouch", "pouches"),
    CIGARETTES("Tobacco", "cigarette", "cigarettes"),
    WEED("Weed / Cannabis", "session", "sessions"),
    ALCOHOL("Alcohol", "alcohol unit", "alcohol units"),
    VAPING("Vaping", "session", "sessions")
}

internal data class Profile(
    val name: String,
    val product: String,
    val strength: Double,
    val baseline: Int,
    val first: Int,
    val bedtime: Int,
    val goal: Goal,
    val quitDate: String,
    val costPerPouch: Double,
    val trackingSince: String = todayDate(),
    val habit: Habit = Habit.POUCHES,
    val reason: String = "",
    val durationMonths: Int? = null,
    val weeklyUnits: Int? = null,
    val countryCode: String = "",
    val currencyCode: String = "",
    val tobacco: TobaccoSetup? = null,
    val reductionPlan: ReductionPlan? = null,
    val vape: VapeSetup? = null,
    val weed: WeedSetup? = null,
    /** Alcohol only: the user's own daily goal targets, as alcohol has no reduction plan. */
    val alcoholGoals: AlcoholGoals? = null,
    /** How many times a craving tool (game, breathing or other tool) was used, by date. */
    val cravingToolUses: Map<String, Int> = emptyMap(),
    /**
     * Goals only count from this date. Habits that existed before goals were added start counting
     * from the day goals arrived, so old history never earns goal coins. Empty means from the start.
     */
    val goalsSince: String = ""
) {
    val unit: String get() = tobacco?.kind?.unit ?: habit.unit
    val units: String get() = tobacco?.kind?.units ?: habit.units
    val habitName: String get() = if (habit == Habit.POUCHES) product else tobacco?.kind?.label ?: habit.label
    /**
     * The habit's type as shown on screen, e.g. "Nicotine Pouches / Snus", never a product name.
     * [habitName] is kept as is because saved craving game records are labelled with it.
     */
    val habitLabel: String get() = tobacco?.kind?.label ?: habit.label
    val dailyBaseline: Double get() = weeklyUnits?.div(7.0) ?: baseline.toDouble()
    val baselineLabel: String get() = weeklyUnits?.let { "$it $units per week" }
        ?: "$baseline $units per day"
}

internal data class HabitPlan(val profile: Profile, val days: Map<String, Day>, val earnedCoins: Set<String>)

internal data class Slot(val minute: Int, val type: SlotType = SlotType.FLEXIBLE)

internal data class PouchProduct(val name: String, val mg: Double, val openingStock: Int? = null)

internal data class PouchCheckIn(
    val products: List<PouchProduct>,
    val used: List<PouchProduct>,
    val craving: Int? = null,
    val trigger: String? = null
) {
    fun remaining(product: PouchProduct): Int? =
        product.openingStock?.minus(used.count { it.name == product.name && it.mg == product.mg })

    fun carryForward() = PouchCheckIn(
        products.map { it.copy(openingStock = remaining(it)?.coerceAtLeast(0)) }, emptyList()
    )

    /**
     * Replaces the product at [index], for a rename or a switch to different stock. The old product is
     * removed so it stops being offered (and stops carrying into new days). Today's uses logged against it
     * move to the new product so the log and stock agree, and an existing entry with the same name and
     * strength is merged in rather than shown twice. [remainingNow] is the stock left now, or null if unknown.
     */
    fun replaceProduct(index: Int, name: String, mg: Double, remainingNow: Int?): PouchCheckIn {
        val old = products.getOrNull(index) ?: return addProduct(name, mg, remainingNow)
        val renamedUsed = used.map { if (it.matches(old.name, old.mg)) it.copy(name = name, mg = mg) else it }
        val replacement = PouchProduct(name, mg, remainingNow?.plus(renamedUsed.count { it.matches(name, mg) }))
        val isDuplicate = { i: Int, p: PouchProduct -> i != index && p.matches(name, mg) }
        // Keep the replacement where the old product was, allowing for any duplicate removed before it.
        val position = products.take(index).filterIndexed { i, p -> !isDuplicate(i, p) }.size
        val kept = products.filterIndexed { i, p -> i != index && !isDuplicate(i, p) }
        return copy(products = kept.toMutableList().apply { add(position, replacement) }, used = renamedUsed)
    }

    /** Adds a second product alongside the others, or updates the stock of a matching one. */
    fun addProduct(name: String, mg: Double, remainingNow: Int?): PouchCheckIn {
        val product = PouchProduct(name, mg, remainingNow?.plus(used.count { it.matches(name, mg) }))
        val index = products.indexOfFirst { it.matches(name, mg) }
        return copy(products = if (index < 0) products + product else products.toMutableList().apply { set(index, product) })
    }

    /** How many of today's logged pouches were this product. */
    fun usedCount(product: PouchProduct): Int = used.count { it.matches(product.name, product.mg) }

    /**
     * Deletes the product at [index]. The last product can't be deleted, as pouch logging needs one.
     * Today's pouches logged as the deleted product move to the first product left, and that product's
     * stock left is kept the same, so the number the user entered doesn't suddenly drop.
     */
    fun removeProduct(index: Int): PouchCheckIn {
        val removed = products.getOrNull(index) ?: return this
        if (products.size < 2) return this
        val kept = products.filterIndexed { i, _ -> i != index }.toMutableList()
        val target = kept.first()
        val moved = usedCount(removed)
        kept[0] = target.copy(openingStock = target.openingStock?.plus(moved))
        val movedUsed = used.map { if (it.matches(removed.name, removed.mg)) kept[0] else it }
        return copy(products = kept, used = movedUsed)
    }

    private fun PouchProduct.matches(otherName: String, otherMg: Double) = name == otherName && mg == otherMg
}

internal data class DrinkLog(
    val name: String,
    val minute: Int,
    val units: Double,
    val volumeMl: Double? = null,
    val abv: Double? = null,
    val alcoholicPourMl: Double? = null
)

internal data class Day(
    val date: String,
    val cap: Int,
    val spacing: Int,
    val bedtime: Int,
    val first: Int,
    val actual: List<Int> = emptyList(),
    val slots: List<Slot> = emptyList(),
    val manual: Boolean = false,
    val status: DayStatus = DayStatus.OPEN,
    val rough: Int? = null,
    val alcoholTotal: Double? = null,
    val drinks: List<DrinkLog> = emptyList(),
    val pouches: PouchCheckIn? = null,
    val vaping: VapeDay? = null,
    val weed: WeedDay? = null,
    /** Daily wellbeing, for every habit: craving intensity 0 to 10 and the main trigger. */
    val craving: Int? = null,
    val trigger: String? = null
) {
    val count: Int? get() = when (status) {
        DayStatus.UNLOGGED -> null
        DayStatus.ROUGH -> vaping?.sessions ?: rough
        else -> if (vaping != null) vaping.sessions else actual.size
    }

    val usageTotal: Double? get() = when {
        status == DayStatus.UNLOGGED -> null
        drinks.isNotEmpty() || alcoholTotal != null -> recordedAlcoholUnits + drinks.sumOf { it.units }
        else -> count?.toDouble()
    }

    val recordedAlcoholUnits: Double get() = alcoholTotal ?: rough?.toDouble() ?: 0.0

    fun plan(keep: List<Slot> = slots.filter { it.type != SlotType.FLEXIBLE }, from: Int = 0): Day {
        val records = keep.filter { it.type == SlotType.SKIPPED }
        val capacity = (cap - actual.size - records.size).coerceAtLeast(0)
        val fixed = keep.filter { it.type != SlotType.SKIPPED }.take(capacity)
        if (manual) return copy(slots = (records + fixed).sortedBy { it.minute })

        val occupied = (actual + fixed.map { it.minute } + records.map { it.minute }).toMutableList()
        val latest = actual.maxOrNull()
        val start = maxOf(from, latest?.plus(spacing)?.let { if (pouches == null) it else maxOf(first, it) } ?: first)
        val generated = mutableListOf<Slot>()
        var candidate = start
        // Every use in the daily cap gets a suggested time. If they don't all fit before bedtime they carry on
        // at the same spacing past bedtime and midnight, up to the end of the following day.
        val latestSuggestion = 2 * 1440 - 1
        while (candidate <= latestSuggestion && generated.size < capacity - fixed.size) {
            val conflict = occupied.filter { kotlin.math.abs(it - candidate) < spacing }.maxOrNull()
            if (conflict != null) {
                candidate = conflict + spacing
            } else {
                generated += Slot(candidate)
                occupied += candidate
                candidate += spacing
            }
        }
        return copy(slots = (records + fixed + generated).sortedBy { it.minute })
    }

    fun move(index: Int, minute: Int, from: Int = 0): Day {
        val replacement = Slot(minute, if (manual) slots[index].type else SlotType.LOCKED)
        val edited = slots.toMutableList().apply { this[index] = replacement }
        return plan(if (manual) edited else edited.filter { it.type != SlotType.FLEXIBLE }, from)
    }

    fun toggleLock(index: Int, from: Int = 0): Day {
        val slot = slots[index]
        if (slot.type == SlotType.LOCKED) {
            // Keep the current suggestion until the next recalculation.
            return copy(slots = slots.toMutableList().apply { this[index] = slot.copy(type = SlotType.FLEXIBLE) })
        }
        val edited = slots.toMutableList().apply { this[index] = slot.copy(type = SlotType.LOCKED) }
        return plan(if (manual) edited else edited.filter { it.type != SlotType.FLEXIBLE }, from)
    }

    fun skip(index: Int, from: Int = 0): Day {
        val edited = slots.toMutableList().apply { this[index] = this[index].copy(type = SlotType.SKIPPED) }
        return plan(if (manual) edited else edited.filter { it.type != SlotType.FLEXIBLE }, from)
    }

    fun log(minute: Int, index: Int? = null, from: Int = 0, product: PouchProduct? = null, use: WeedUse? = null): Day {
        if (status != DayStatus.OPEN) return this
        val consumed = index ?: slots.indices.filter { slots[it].type != SlotType.SKIPPED }
            .minByOrNull { kotlin.math.abs(slots[it].minute - minute) }
        val remaining = slots.filterIndexed { i, slot ->
            (i != consumed || product != null && index == null) && (manual || slot.type != SlotType.FLEXIBLE)
        }
        return appendActual(minute, product, use).plan(remaining, from)
    }

    /**
     * Adds a remembered use to a finished or rough day. A rough total already includes its timed entries,
     * so adding one to a rough day also raises the total by one.
     */
    fun addToFinishedDay(minute: Int, product: PouchProduct? = null, use: WeedUse? = null): Day = when (status) {
        DayStatus.FINISHED -> appendActual(minute, product, use)
        DayStatus.ROUGH -> appendActual(minute, product, use).copy(rough = (rough ?: actual.size).coerceAtLeast(actual.size) + 1)
        else -> this
    }

    private fun appendActual(minute: Int, product: PouchProduct?, use: WeedUse? = null): Day {
        val sorted = (actual + minute).withIndex().sortedBy { it.value }
        val checkIn = pouches?.let { data ->
            val items = data.used + (product ?: data.products.first())
            data.copy(used = sorted.map { items[it.index] })
        }
        val weedDay = weed?.let { data ->
            val items = data.uses + (use ?: WeedUse(null))
            data.copy(uses = sorted.map { items[it.index] })
        }
        return copy(actual = sorted.map { it.value }, pouches = checkIn, weed = weedDay)
    }

    fun deleteEntry(habit: Habit, index: Int, from: Int = 0): Day = when (habit) {
        Habit.ALCOHOL -> copy(drinks = drinks.filterIndexed { i, _ -> i != index })
        Habit.VAPING -> copy(vaping = vaping?.let { data ->
            val removed = data.entries.getOrNull(index)
            val entries = data.entries.filterIndexed { i, _ -> i != index }
            // On a rough day the total includes its timed sessions, so it shrinks with them.
            val rough = data.roughSessions?.let { total ->
                if (status != DayStatus.ROUGH || removed == null) total
                else (total - removed.sessions).coerceAtLeast(entries.sumOf { it.sessions })
            }
            data.copy(entries = entries, roughSessions = rough)
        })
        else -> if (index !in actual.indices) this else {
            val edited = copy(
                actual = actual.filterIndexed { i, _ -> i != index },
                // On a rough day the total includes its timed entries, so it shrinks with them.
                rough = if (status == DayStatus.ROUGH) rough?.let { (it - 1).coerceAtLeast(actual.size - 1) } else rough,
                pouches = pouches?.let { data ->
                    data.copy(used = data.used.filterIndexed { i, _ -> i != index })
                },
                weed = weed?.let { data -> data.copy(uses = data.uses.filterIndexed { i, _ -> i != index }) }
            )
            if (status == DayStatus.OPEN) edited.plan(from = from) else edited
        }
    }

    fun editActual(index: Int, minute: Int, from: Int): Day {
        val times = actual.toMutableList().apply { this[index] = minute }
        val sorted = times.withIndex().sortedBy { it.value }
        return copy(
            actual = sorted.map { it.value },
            pouches = pouches?.let { data -> data.copy(used = sorted.map { data.used[it.index] }) },
            weed = weed?.let { data -> data.copy(uses = sorted.map { data.uses[it.index] }) }
        ).plan(from = from, keep = if (manual) slots else slots.filter { it.type != SlotType.FLEXIBLE })
    }

    fun finish(): Day = copy(status = DayStatus.FINISHED)
    fun reopen(): Day = if (status == DayStatus.FINISHED) copy(status = DayStatus.OPEN) else this
}

/**
 * Logging, editing and deleting pouches all assume pouches.used lines up one to one with actual,
 * and that at least one product exists. Saved data that breaks either rule would crash those
 * actions, so it is repaired when loaded. Valid data is returned unchanged.
 */
internal fun Day.withRepairedPouches(): Day {
    val data = pouches ?: return this
    val products = data.products.ifEmpty { data.used.distinct() }
    // No product to fall back on: let the Today screen rebuild the check-in from the profile.
    if (products.isEmpty()) return copy(pouches = null)
    val filler = data.used.lastOrNull() ?: products.first()
    val used = when {
        data.used.size > actual.size -> data.used.take(actual.size)
        data.used.size < actual.size -> data.used + List(actual.size - data.used.size) { filler }
        else -> data.used
    }
    return if (products == data.products && used == data.used) this
        else copy(pouches = data.copy(products = products, used = used))
}

/** Days saved before wellbeing applied to every habit kept it inside the pouch check-in; bring it up a level. */
internal fun Day.withWellbeingFromPouches(): Day {
    if (craving != null || trigger != null) return this
    val data = pouches ?: return this
    return if (data.craving == null && data.trigger == null) this else copy(craving = data.craving, trigger = data.trigger)
}

/** What the user says happened on a missed day, or how they correct a rough or unlogged one. */
internal enum class MissedDayChoice { AS_LOGGED, NONE, ROUGH_TOTAL, UNKNOWN }

/** What has been logged with times on this day: drinks in UK units, vape sessions, or uses for other habits. */
internal fun Day.loggedAmount(habit: Habit): Double = when (habit) {
    Habit.ALCOHOL -> drinks.sumOf { it.units }
    Habit.VAPING -> vaping?.entries.orEmpty().sumOf { it.sessions }.toDouble()
    else -> actual.size.toDouble()
}

/**
 * The saved, closed day for a missed-day or correction choice. Returns null when the rough total is missing,
 * negative, or less than what was already logged (a rough total always includes the logged entries).
 */
internal fun Day.resolveMissed(habit: Habit, choice: MissedDayChoice, total: Double? = null): Day? = when (choice) {
    MissedDayChoice.AS_LOGGED -> copy(status = DayStatus.FINISHED, rough = null,
        alcoholTotal = if (habit == Habit.ALCOHOL) null else alcoholTotal,
        vaping = vaping?.copy(roughSessions = null))
    MissedDayChoice.UNKNOWN -> copy(status = DayStatus.UNLOGGED)
    MissedDayChoice.NONE -> resolveMissed(habit, MissedDayChoice.ROUGH_TOTAL, 0.0)
    MissedDayChoice.ROUGH_TOTAL -> {
        val logged = loggedAmount(habit)
        if (total == null || total < 0 || total < logged - 1e-9 || total > 9999) null
        else when (habit) {
            Habit.ALCOHOL -> copy(status = DayStatus.ROUGH, rough = null, alcoholTotal = total - logged)
            Habit.VAPING -> copy(status = DayStatus.ROUGH, vaping = (vaping ?: VapeDay()).copy(roughSessions = total.toInt()))
            else -> copy(status = DayStatus.ROUGH, rough = total.toInt())
        }
    }
}

internal data class Tracker(
    val profile: Profile? = null,
    val appearance: Appearance = Appearance.LIGHT,
    val days: Map<String, Day> = emptyMap(),
    val earnedCoins: Set<String> = emptySet(),
    val clockFormat: ClockFormat = ClockFormat.HOURS_24,
    val otherPlans: List<HabitPlan> = emptyList(),
    val theme: AccentTheme = AccentTheme.DEFAULT,
    val reading: ReadingPreferences = ReadingPreferences(),
    /** Daily and weekly goals can be turned off in Settings. */
    val goalsEnabled: Boolean = true,
    /** The one-time note that introduces goals has been seen. */
    val goalsIntroSeen: Boolean = false
) {
    fun addHabit(profile: Profile): Tracker =
        copy(profile = profile, days = emptyMap(), earnedCoins = emptySet(), otherPlans = otherPlans + currentPlan())

    fun switchHabit(index: Int): Tracker {
        val next = otherPlans[index]
        return copy(profile = next.profile, days = next.days, earnedCoins = next.earnedCoins,
            otherPlans = otherPlans.toMutableList().apply { this[index] = currentPlan().single() })
    }

    fun deleteHabit(index: Int?): Tracker = when {
        index != null -> copy(otherPlans = otherPlans.filterIndexed { position, _ -> position != index })
        otherPlans.isNotEmpty() -> switchHabit(0).deleteHabit(0)
        else -> copy(profile = null, days = emptyMap(), earnedCoins = emptySet())
    }

    private fun currentPlan(): List<HabitPlan> =
        profile?.let { listOf(HabitPlan(it, days, unlockedCoins())) }.orEmpty()

    val tobaccoUses: Double get() {
        val since = requireNotNull(profile).trackingSince
        return days.values.filter { it.date >= since }.sumOf { it.count?.toDouble() ?: 0.0 }
    }

    fun withDay(day: Day): Tracker {
        val updated = copy(days = days + (day.date to day))
        return updated.copy(earnedCoins = updated.unlockedCoins())
    }

    fun suggestedCap(date: String): Int {
        val setup = requireNotNull(profile)
        setup.reductionPlan?.let { return it.capOn(date) }
        if (setup.quitDate.isNotEmpty() && date >= setup.quitDate) return 0
        val completed = days.values.filter { it.date < date && it.status != DayStatus.OPEN && it.count != null }
        if (setup.goal == Goal.CUT_DOWN) return (setup.baseline - 1).coerceAtLeast(1)
        val initial = (setup.baseline - 1).coerceAtLeast(1)
        val onPlan = completed.count { it.cap > 0 && requireNotNull(it.count) <= it.cap }
        return (initial - onPlan / 3).coerceAtLeast(0)
    }

    fun pouchCheckIn(date: String, actualCount: Int = 0): PouchCheckIn {
        val setup = requireNotNull(profile)
        val previous = days.values.filter { it.date < date && it.pouches != null }.maxByOrNull { it.date }
        val carried = previous?.pouches?.carryForward()
            ?: PouchCheckIn(listOf(PouchProduct(setup.product, setup.strength)), emptyList())
        return carried.copy(used = List(actualCount) { carried.products.first() })
    }

    fun pendingDay(today: String): String? {
        var date = profile?.trackingSince ?: return null
        while (date < today) {
            val status = days[date]?.status
            if (status == null || status == DayStatus.OPEN) return date
            date = shiftDate(date, 1)
        }
        return null
    }

    /**
     * The day before [calendarDate] when it is still open and today has not been started.
     * A day only ends when the user finishes it (or starts the next one), never at midnight or bedtime.
     */
    fun carriedOverDay(calendarDate: String): String? {
        val yesterday = shiftDate(calendarDate, -1)
        return yesterday.takeIf { days[it]?.status == DayStatus.OPEN && days[calendarDate] == null }
    }

    fun streak(today: String): Int {
        var date = today
        val current = days[date]
        if (current == null || (current.status == DayStatus.OPEN && current.usageTotal == 0.0)) {
            date = shiftDate(date, -1)
        }
        var count = 0
        while (days[date]?.usageTotal == 0.0) {
            count++
            date = shiftDate(date, -1)
        }
        return count
    }
}

/** A time entered while yesterday is still open: times up to now are after midnight, later ones are last evening. */
internal fun carriedOverMinute(minute: Int, now: Int): Int = if (minute <= now) minute + 1440 else minute

internal fun parseTime(value: String): Int? {
    val match = Regex("""(\d{1,2}):(\d{2})""").matchEntire(value.trim()) ?: return null
    val (h, m) = match.destructured
    val hour = h.toInt()
    val minute = m.toInt()
    if (hour == 24 && minute == 0) return 1440
    return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
}

internal fun timeLabel(minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

internal fun timeLabel(minute: Int, format: ClockFormat): String {
    if (format == ClockFormat.HOURS_24) return timeLabel(minute)
    val hour = minute / 60 % 24
    return String.format(Locale.ROOT, "%d:%02d %s", (hour + 11) % 12 + 1, minute % 60,
        if (hour < 12) "AM" else "PM")
}

internal fun bedtimeMinute(time: Int, usualFirst: Int): Int =
    if (time < usualFirst) time + 1440 else time

internal fun bedtimeLabel(minute: Int, format: ClockFormat = ClockFormat.HOURS_24): String =
    if (minute >= 1440)
        "${timeLabel(minute - 1440, format)} next day" else timeLabel(minute, format)

internal fun minuteNow(): Int = Calendar.getInstance().let {
    it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
}

private fun dateFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }

internal fun todayDate(): String = dateFormat().format(Calendar.getInstance().time)

internal fun validDate(date: String): Boolean =
    Regex("""\d{4}-\d{2}-\d{2}""").matches(date) &&
        runCatching { dateFormat().parse(date) != null }.getOrDefault(false)

internal fun dateLabel(date: String): String =
    date.split('-').asReversed().joinToString("-")

internal fun parseDateLabel(value: String): String? {
    val input = value.trim()
    if (!Regex("""\d{2}-\d{2}-\d{4}""").matches(input)) return null
    return input.split('-').asReversed().joinToString("-").takeIf(::validDate)
}

internal fun shiftDate(date: String, amount: Int): String {
    val format = dateFormat()
    val calendar = Calendar.getInstance().apply {
        time = requireNotNull(format.parse(date))
        add(Calendar.DATE, amount)
    }
    return format.format(calendar.time)
}
