package com.example.weanit

internal enum class VapeSupply(val label: String, val item: String) {
    POD("Prefilled pods or cartridges", "pod"),
    LIQUID("Bottled e-liquid", "bottle"),
    DISPOSABLE("Disposable device", "device"),
    USAGE("Usage only", "")
}

internal data class VapeCycle(
    val opened: String, val finished: String,
    val sessions: Int? = null, val puffs: Long? = null, val finishedMinute: Int? = null,
    val productLabel: String? = null, val openingKnown: Boolean = true
)

internal data class VapeProduct(
    val name: String,
    val flavour: String = "",
    val mg: Double? = null,
    val ml: Double? = null,
    val usualDays: Double? = null,
    val spares: Int? = null,
    val opened: String? = null,
    val cycles: List<VapeCycle> = emptyList(),
    val packCount: Int? = null,
    val packPrice: Double? = null,
    val openingDateKnown: Boolean = true,
    val openedMinute: Int? = null
) {
    val label: String get() = listOfNotNull(
        name.takeIf { it.isNotBlank() }, flavour.takeIf { it.isNotBlank() },
        mg?.let { "${it.strengthInput()} mg/mL" }
    ).joinToString(" · ").ifBlank { "My vape" }
}

internal data class VapePurchase(val date: String, val price: Double)

internal data class VapeSetup(
    val supply: VapeSupply = VapeSupply.USAGE,
    val device: String = "",
    val typicalPuffs: Int? = null,
    val usualSpend: Double? = null,
    val products: List<VapeProduct> = emptyList(),
    val selected: Int = 0,
    val purchases: List<VapePurchase> = emptyList(),
    val minimumGap: Int? = null,
    val freeFrom: Int? = null,
    val freeTo: Int? = null
) {
    val product: VapeProduct? get() = products.getOrNull(selected)
    fun withProduct(product: VapeProduct): VapeSetup =
        copy(products = products.toMutableList().apply { set(selected, product) })
}

internal data class VapeEntry(
    val start: Int,
    val end: Int = start + 1,
    val sessions: Int = 1,
    val puffs: Long? = null,
    val productLabel: String? = null,
    val estimated: Boolean = false,
    val fromCounter: Boolean = false,
    val productIndex: Int? = null
) {
    fun overlaps(other: VapeEntry): Boolean = start < other.end && other.start < end
}

internal data class VapeDay(
    val entries: List<VapeEntry> = emptyList(),
    val roughSessions: Int? = null,
    val roughPuffs: Long? = null,
    val counterPuffs: Long? = null,
    val withinPlan: Boolean? = null,
    val liquidMl: Double? = null,
    val planned: Boolean = false
) {
    val sessions: Int? get() = roughSessions ?: entries.takeIf { it.isNotEmpty() }?.sumOf { it.sessions }
    val puffs: Long? get() = counterPuffs ?: if (roughSessions != null) roughPuffs
        else entries.takeIf { it.isNotEmpty() && it.all { entry -> entry.puffs != null } }?.sumOf { it.puffs ?: 0L }
    val puffsFromCounter: Boolean get() = counterPuffs != null ||
        (roughSessions == null && entries.isNotEmpty() && entries.all { it.fromCounter })
    val isEstimated: Boolean get() = roughSessions != null || entries.any { it.estimated }
}

internal fun estimatedVapeSessions(start: Int, end: Int, interval: Int): Int? =
    if (start < end && interval in 1..1440) ((end - start + interval - 1) / interval) else null

internal fun VapeProduct.finishDisposable(
    history: Map<String, Day>, fallbackStart: String, today: String, minute: Int, productIndex: Int
): VapeProduct {
    val start = opened ?: fallbackStart
    val previous = cycles.lastOrNull()
    val entries = history.values.filter { it.date in start..today }.flatMap { day ->
        day.vaping?.entries.orEmpty().filter { entry ->
            (entry.productIndex?.let { it == productIndex } ?: (entry.productLabel == label)) &&
                (day.date != start || openedMinute == null || entry.start >= openedMinute) &&
                (previous == null || day.date > previous.finished ||
                    (day.date == previous.finished && previous.finishedMinute?.let { entry.start > it } == true)) &&
                (day.date != today || entry.start <= minute)
        }
    }
    val sessions = entries.takeIf { it.isNotEmpty() }?.sumOf { it.sessions }
    val puffs = entries.takeIf { it.isNotEmpty() && it.all { entry -> entry.puffs != null } }?.sumOf { it.puffs ?: 0L }
    return copy(opened = null, openedMinute = null,
        cycles = cycles + VapeCycle(start, today, sessions, puffs, minute, label, opened != null && openingDateKnown))
}
