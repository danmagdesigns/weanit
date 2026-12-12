package com.example.weanit

import java.io.Serializable
import java.text.NumberFormat

/** What a weed amount is counted in. NONE is for methods with no measurable amount. */
internal enum class WeedUnit(val one: String, val many: String, val symbol: String) {
    GRAMS("gram", "grams", "g"),
    PIECES("piece", "pieces", ""),
    CARTRIDGES("cartridge", "cartridges", ""),
    NONE("session", "sessions", "")
}

internal enum class WeedMethod(val label: String, val unit: WeedUnit) {
    JOINT("Joint", WeedUnit.GRAMS),
    JOINT_WITH_TOBACCO("Joint with tobacco", WeedUnit.GRAMS),
    BONG("Bong", WeedUnit.GRAMS),
    VAPE_HERB("Vape (dry herb)", WeedUnit.GRAMS),
    VAPE_CARTRIDGE("Vape (oil cartridge)", WeedUnit.CARTRIDGES),
    FOOD("Food, e.g. brownies", WeedUnit.PIECES),
    OTHER("Something else", WeedUnit.NONE);

    /** Grams and pieces can be counted per use. A cartridge lasts many sessions, so it is tracked by stock instead. */
    val asksAmount: Boolean get() = unit == WeedUnit.GRAMS || unit == WeedUnit.PIECES
}

internal enum class WeedTracking(val label: String, val detail: String) {
    SESSIONS("Sessions only", "Count each time you use."),
    AMOUNTS("Sessions and amounts", "Also record how much you use each time."),
    STOCK("Sessions, amounts and stock", "Also track what you have left, what you buy and what you spend.")
}

internal enum class WeedStockKind { READING, PURCHASE }

/** A stock reading ("I have 1.2 g left") or a purchase ("bought 3.5 g for £35"), in the order they were entered. */
internal data class WeedStockEvent(
    val date: String,
    val minute: Int,
    val unit: WeedUnit,
    val kind: WeedStockKind,
    val amount: Double,
    val price: Double? = null
)

internal data class WeedSetup(
    val mainMethod: WeedMethod,
    val tracking: WeedTracking,
    val stock: List<WeedStockEvent> = emptyList(),
    val stockCheckSkipped: String? = null,
    val tobaccoOfferAnswered: Boolean = false
) {
    val tracksAmounts: Boolean get() = tracking != WeedTracking.SESSIONS
    val tracksStock: Boolean get() = tracking == WeedTracking.STOCK

    /** Units the user keeps stock in: the main method's unit plus any unit they have bought or weighed. */
    val stockUnits: List<WeedUnit>
        get() = (listOf(mainMethod.unit) + stock.map { it.unit }).filter { it != WeedUnit.NONE }.distinct()

    fun recordReading(date: String, minute: Int, unit: WeedUnit, amount: Double) =
        copy(stock = stock + WeedStockEvent(date, minute, unit, WeedStockKind.READING, amount))

    fun recordPurchase(date: String, minute: Int, unit: WeedUnit, amount: Double, price: Double?) =
        copy(stock = stock + WeedStockEvent(date, minute, unit, WeedStockKind.PURCHASE, amount, price))
}

/** One logged use. method is null for uses logged before weed tracking was set up. */
internal data class WeedUse(val method: WeedMethod?, val amount: Double? = null)

/** Weed uses for a day, lined up one to one with Day.actual. */
internal data class WeedDay(val uses: List<WeedUse>)

/** Answers from the weed setup questions, kept while the user fills them in. */
internal data class WeedDraft(
    val method: WeedMethod? = null,
    val tracking: WeedTracking = WeedTracking.SESSIONS,
    val stockNow: String = ""
) : Serializable {
    /** The amount on hand, or null when it was left blank. Throws nothing: invalid text is reported by [valid]. */
    private val stockAmount: Double? get() = stockNow.amount()

    val valid: Boolean get() = method != null && (stockNow.isBlank() || stockAmount != null)

    fun setup(existing: WeedSetup?, date: String, minute: Int): WeedSetup? {
        val chosen = method ?: return null
        if (!valid) return null
        val base = existing?.copy(mainMethod = chosen, tracking = tracking) ?: WeedSetup(chosen, tracking)
        val amount = stockAmount
        return if (tracking == WeedTracking.STOCK && amount != null && chosen.unit != WeedUnit.NONE)
            base.recordReading(date, minute, chosen.unit, amount) else base
    }

    companion object {
        fun from(setup: WeedSetup?) = WeedDraft(setup?.mainMethod, setup?.tracking ?: WeedTracking.SESSIONS)
    }
}

internal fun weedAmountLabel(amount: Double, unit: WeedUnit): String {
    val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(amount)
    return when (unit) {
        WeedUnit.GRAMS -> "$number g"
        else -> "$number ${if (amount == 1.0) unit.one else unit.many}"
    }
}

internal fun WeedUse.label(): String = when (method) {
    null -> "Method not recorded"
    else -> method.label + (amount?.let { " · " + weedAmountLabel(it, method.unit) }.orEmpty())
}

/** Minutes since a fixed date, so uses logged after midnight (minute 1440 and above) sort correctly. */
private fun stamp(date: String, minute: Int): Long = planDaysBetween("2000-01-01", date) * 1440L + minute

private data class TimedUse(val stamp: Long, val use: WeedUse)

private fun Collection<Day>.weedUses(): List<TimedUse> = flatMap { day ->
    val uses = day.weed?.uses.orEmpty()
    day.actual.mapIndexedNotNull { index, minute -> uses.getOrNull(index)?.let { TimedUse(stamp(day.date, minute), it) } }
}.sortedBy { it.stamp }

/** The most recent use with a known method, used for "Same as last time". */
internal fun lastWeedUse(days: Collection<Day>): WeedUse? = days.weedUses().lastOrNull { it.use.method != null }?.use

/** The most recent amount logged for [method], used to pre-fill the amount box. */
internal fun lastWeedAmount(days: Collection<Day>, method: WeedMethod): Double? =
    days.weedUses().lastOrNull { it.use.method == method && it.use.amount != null }?.use?.amount

/** Total logged amount per unit for one day. */
internal fun Day.weedTotals(): Map<WeedUnit, Double> = weed?.uses.orEmpty()
    .filter { it.method?.asksAmount == true && it.amount != null }
    .groupBy { requireNotNull(it.method).unit }
    .mapValues { (_, uses) -> uses.sumOf { requireNotNull(it.amount) } }

/**
 * Stock left in [unit]: the latest reading, plus purchases after it, minus logged amounts after it.
 * With no reading yet, counting starts from the first purchase. Null when nothing is known.
 */
internal fun WeedSetup.stockLeft(days: Collection<Day>, unit: WeedUnit): Double? {
    val events = stock.withIndex().filter { it.value.unit == unit }
    if (events.isEmpty()) return null
    fun key(event: IndexedValue<WeedStockEvent>) = stamp(event.value.date, event.value.minute) to event.index
    val order = compareBy<Pair<Long, Int>>({ it.first }, { it.second })
    val reading = events.filter { it.value.kind == WeedStockKind.READING }.maxWithOrNull(compareBy(order) { key(it) })
    val start = reading?.let(::key) ?: events.map(::key).minWith(order)
    val bought = events.filter {
        it.value.kind == WeedStockKind.PURCHASE && (if (reading == null) order.compare(key(it), start) >= 0 else order.compare(key(it), start) > 0)
    }.sumOf { it.value.amount }
    val used = days.weedUses().filter {
        it.stamp > start.first && it.use.method?.let { method -> method.unit == unit && method.asksAmount } == true
    }.sumOf { it.use.amount ?: 0.0 }
    return (reading?.value?.amount ?: 0.0) + bought - used
}

/** Average price per unit from the last five priced purchases in [unit]. */
internal fun WeedSetup.pricePerUnit(unit: WeedUnit): Double? {
    val priced = stock.filter { it.unit == unit && it.kind == WeedStockKind.PURCHASE && it.price != null && it.amount > 0 }
        .takeLast(5)
    if (priced.isEmpty()) return null
    return priced.sumOf { requireNotNull(it.price) } / priced.sumOf { it.amount }
}

/** Real money spent, from recorded purchases. */
internal val WeedSetup.spent: Double get() = stock.filter { it.kind == WeedStockKind.PURCHASE }.sumOf { it.price ?: 0.0 }

/** Estimated cost of one use: amount times the real price per unit when known, otherwise the usual cost per session. */
internal fun WeedSetup.useCost(use: WeedUse, costPerSession: Double): Double {
    val method = use.method
    val amount = use.amount
    val price = method?.takeIf { it.asksAmount }?.let { pricePerUnit(it.unit) }
    return if (amount != null && price != null) amount * price else costPerSession
}

/**
 * Estimated savings for a weed plan: the usual daily cost minus each finished day's estimated cost.
 * Without amounts or prices this is identical to the session-based estimate used by other habits.
 */
internal fun Profile.weedSavings(days: Collection<Day>): Double {
    val setup = weed
    val usualDaily = dailyBaseline * costPerPouch
    return days.filter { it.status != DayStatus.OPEN && it.usageTotal != null }.sumOf { day ->
        val uses = day.weed?.uses
        if (setup == null || uses == null || day.status == DayStatus.ROUGH || uses.size != day.actual.size) {
            (dailyBaseline - requireNotNull(day.usageTotal)) * costPerPouch
        } else usualDaily - uses.sumOf { setup.useCost(it, costPerPouch) }
    }
}

/** The one-time "wean off tobacco too?" offer for people whose main method is a joint with tobacco. */
internal fun Tracker.offersTobaccoAlongsideWeed(today: String): Boolean {
    val current = profile ?: return false
    val setup = current.weed ?: return false
    val hasTobacco = current.habit == Habit.CIGARETTES || otherPlans.any { it.profile.habit == Habit.CIGARETTES }
    return current.habit == Habit.WEED && setup.mainMethod == WeedMethod.JOINT_WITH_TOBACCO &&
        !setup.tobaccoOfferAnswered && !hasTobacco && planDaysBetween(current.trackingSince, today) >= 7
}

/** True when the daily "how much do you have left?" check should be shown today. */
internal fun WeedSetup.stockCheckDue(today: String): Boolean =
    tracksStock && stockUnits.isNotEmpty() && stockCheckSkipped != today &&
        stock.none { it.kind == WeedStockKind.READING && it.date == today }

/** Keeps weed uses lined up with actual times, like pouches. Valid data is returned unchanged. */
internal fun Day.withRepairedWeed(): Day {
    val data = weed ?: return this
    val uses = when {
        data.uses.size > actual.size -> data.uses.take(actual.size)
        data.uses.size < actual.size -> data.uses + List(actual.size - data.uses.size) { WeedUse(null) }
        else -> return this
    }
    return copy(weed = data.copy(uses = uses))
}
