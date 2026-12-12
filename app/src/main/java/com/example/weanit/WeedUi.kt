package com.example.weanit

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.abs

/** Setup questions for weed, used in onboarding and in the weed tracking settings. */
@Composable
internal fun WeedSetupFields(draft: WeedDraft, change: (WeedDraft) -> Unit) {
    CenteredHeading("How do you usually use it?", MaterialTheme.typography.titleMedium)
    Body("You can pick a different way each time you log. This one is the starting choice.")
    WeedMethod.entries.forEach { method ->
        Choice(method.label, draft.method == method) { change(draft.copy(method = method)) }
    }
    CenteredHeading("What would you like to track?", MaterialTheme.typography.titleMedium)
    WeedTracking.entries.forEach { level ->
        Choice(level.label, draft.tracking == level) { change(draft.copy(tracking = level)) }
    }
    Body(draft.tracking.detail)
    val unit = draft.method?.unit
    if (draft.tracking == WeedTracking.STOCK && unit != null && unit != WeedUnit.NONE) {
        Field("How much do you have right now? (${unit.many}, optional)", draft.stockNow) {
            change(draft.copy(stockNow = it))
        }
        if (unit == WeedUnit.GRAMS) Body("If you have scales, weigh it for the most accurate count.")
    }
}

/** Dialog for setting up weed tracking on an existing plan, or changing it later. */
@Composable
internal fun WeedSetupDialog(current: WeedSetup?, dismiss: () -> Unit, save: (WeedSetup) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(WeedDraft.from(current)) }
    var error by rememberSaveable { mutableStateOf(false) }
    DialogContent(if (current == null) "Set up weed tracking" else "Weed tracking settings", dismiss) {
        Body("Your sessions, streaks and achievements stay as they are.")
        WeedSetupFields(draft) { draft = it; error = false }
        if (error) Text("Choose how you usually use it, and enter what you have as a number or leave it blank.",
            color = MaterialTheme.colorScheme.error)
        Primary("Save") {
            val setup = draft.setup(current, todayDate(), minuteNow())
            if (setup == null) error = true else save(setup)
        }
    }
}

/** The method for this log: the user's choice, else the last method used, else their usual method. */
internal fun weedMethodFor(chosen: WeedMethod?, lastUse: WeedUse?, setup: WeedSetup): WeedMethod =
    chosen ?: lastUse?.method ?: setup.mainMethod

/** The amount box text: the user's typing, else the last amount for this method, else 1 piece for food. */
internal fun weedAmountFor(typed: String?, method: WeedMethod, days: Collection<Day>): String =
    typed ?: lastWeedAmount(days, method)?.strengthInput() ?: if (method.unit == WeedUnit.PIECES) "1" else ""

/** The use to save, or null when the amount typed is not a valid number. */
internal fun weedUseFor(setup: WeedSetup, method: WeedMethod, amountText: String): WeedUse? = when {
    !setup.tracksAmounts || !method.asksAmount -> WeedUse(method)
    amountText.isBlank() -> WeedUse(method, null)
    else -> amountText.amount()?.takeIf { it > 0 }?.let { WeedUse(method, it) }
}

/** Method and amount choices shown inside the weed log dialogs. */
@Composable
internal fun WeedUsePicker(
    setup: WeedSetup, sameAsLastTime: WeedUse?, method: WeedMethod, amount: String, invalid: Boolean,
    chooseMethod: (WeedMethod) -> Unit, changeAmount: (String) -> Unit
) {
    sameAsLastTime?.let { Body("Same as last time · ${it.label()}. Change anything below if this time was different.") }
    CenteredHeading("How did you use it?", MaterialTheme.typography.titleMedium)
    WeedMethod.entries.forEach { option -> Choice(option.label, option == method) { chooseMethod(option) } }
    if (setup.tracksAmounts && method.asksAmount) {
        Field(if (method.unit == WeedUnit.GRAMS) "Amount (g)" else "Pieces", amount, change = changeAmount)
        Body("Leave it blank if you're not sure.")
    }
    if (invalid) Text("Enter an amount above 0, or leave it blank.", color = MaterialTheme.colorScheme.error)
}

/** Weed panel on Today: daily stock check, amounts used, stock, money, and the tobacco offer. */
@Composable
internal fun WeedTodayPanel(
    tracker: Tracker, setup: WeedSetup, day: Day?, today: String,
    saveSetup: (WeedSetup) -> Unit, addTobacco: (() -> Unit)?
) {
    val profile = requireNotNull(tracker.profile)
    val days = tracker.days.values
    var dialog by rememberSaveable { mutableStateOf("") }
    var comparison by rememberSaveable { mutableStateOf<String?>(null) }

    if (setup.stockCheckDue(today)) Panel {
        CenteredHeading("How much do you have left?", MaterialTheme.typography.titleMedium)
        Body("A quick check each day keeps your stock count right. If you have scales, weigh it.")
        Primary("Enter what's left") { dialog = "stock" }
        Secondary("Skip today") { saveSetup(setup.copy(stockCheckSkipped = today)) }
    }
    if (setup.tracksAmounts) Panel {
        CenteredHeading("Used today", MaterialTheme.typography.titleMedium)
        val totals = day?.weedTotals().orEmpty()
        Body(if (totals.isEmpty()) "No amounts logged yet today."
            else totals.entries.joinToString(" · ") { (unit, amount) -> weedAmountLabel(amount, unit) })
    }
    if (setup.tracksStock) Panel {
        CenteredHeading("Stock and money", MaterialTheme.typography.titleMedium)
        SummaryFigures(setup.stockUnits.map { unit ->
            val left = setup.stockLeft(days, unit)
            SummaryValue("${unit.many.replaceFirstChar { it.uppercase() }} left",
                left?.let { weedAmountLabel(it.coerceAtLeast(0.0), unit) } ?: "Not known")
        })
        SummaryFigures(listOfNotNull(
            SummaryValue("Spent", profile.moneyLabel(setup.spent))
                .takeIf { setup.stock.any { it.kind == WeedStockKind.PURCHASE } },
            SummaryValue("Saved so far", profile.moneyLabel(profile.weedSavings(days)))
        ))
        Body("Stock left and savings are estimates from your logs, stock checks and purchases. Spent is from the prices you entered.")
        Primary("Bought more") { dialog = "bought" }
        Secondary("Update what's left") { dialog = "stock" }
    }
    if (addTobacco != null && tracker.offersTobaccoAlongsideWeed(today)) Panel {
        CenteredHeading("Wean off tobacco too?", MaterialTheme.typography.titleMedium)
        Body("You usually smoke joints with tobacco. Would you like a plan to cut down on tobacco as well? " +
            "It gets its own plan, and you can switch between your habits at the top of Today.")
        Primary("Add a tobacco plan") {
            saveSetup(setup.copy(tobaccoOfferAnswered = true))
            addTobacco()
        }
        Secondary("No thanks") { saveSetup(setup.copy(tobaccoOfferAnswered = true)) }
    }

    when (dialog) {
        "stock" -> WeedStockDialog(setup, days, today, dismiss = { dialog = "" }) { updated, message ->
            saveSetup(updated)
            dialog = ""
            comparison = message
        }
        "bought" -> WeedPurchaseDialog(profile, setup, today, dismiss = { dialog = "" }) {
            saveSetup(it)
            dialog = ""
        }
    }
    comparison?.let { message ->
        AlertDialog(
            onDismissRequest = { comparison = null },
            title = { Text("Stock updated") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { comparison = null }) { Text("OK") } }
        )
    }
}

/** Compares a stock reading with what the logs suggested, in plain words. Null when there is nothing to compare. */
internal fun weedStockComparison(unit: WeedUnit, expected: Double?, reading: Double): String? {
    if (expected == null) return null
    val difference = expected.coerceAtLeast(0.0) - reading
    if (abs(difference) < (if (unit == WeedUnit.GRAMS) 0.05 else 0.5)) return "Your count matches your logs."
    val gap = weedAmountLabel(abs(difference), unit)
    return "Your logs suggested about ${weedAmountLabel(expected.coerceAtLeast(0.0), unit)} left. " +
        "You entered ${weedAmountLabel(reading, unit)}, so about $gap " +
        (if (difference > 0) "more was used than logged." else "less was used than logged.") +
        " Your usual amounts might need adjusting."
}

@Composable
private fun WeedStockDialog(
    setup: WeedSetup, days: Collection<Day>, today: String, dismiss: () -> Unit,
    save: (WeedSetup, String?) -> Unit
) {
    var grams by rememberSaveable { mutableStateOf("") }
    var pieces by rememberSaveable { mutableStateOf("") }
    var cartridges by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf(false) }
    fun text(unit: WeedUnit) = when (unit) {
        WeedUnit.GRAMS -> grams
        WeedUnit.PIECES -> pieces
        else -> cartridges
    }
    DialogContent("What do you have left?", dismiss) {
        Body("Enter what you have right now. Leave any line blank to keep its current count.")
        setup.stockUnits.forEach { unit ->
            val label = when (unit) {
                WeedUnit.GRAMS -> "Grams left"
                WeedUnit.PIECES -> "Pieces left (e.g. brownies)"
                else -> "Cartridges left"
            }
            Field(label, text(unit)) { value ->
                error = false
                when (unit) {
                    WeedUnit.GRAMS -> { grams = value }
                    WeedUnit.PIECES -> { pieces = value }
                    else -> { cartridges = value }
                }
            }
        }
        if (error) Text("Enter at least one amount, as a number of 0 or more.", color = MaterialTheme.colorScheme.error)
        Primary("Save") {
            val entries = setup.stockUnits.filter { text(it).isNotBlank() }.map { it to text(it).amount() }
            if (entries.isEmpty() || entries.any { it.second == null }) {
                error = true
            } else {
                val minute = minuteNow()
                val messages = entries.mapNotNull { (unit, amount) ->
                    weedStockComparison(unit, setup.stockLeft(days, unit), requireNotNull(amount))
                }
                val updated = entries.fold(setup) { current, (unit, amount) ->
                    current.recordReading(today, minute, unit, requireNotNull(amount))
                }
                save(updated, messages.joinToString("\n\n").takeIf { it.isNotEmpty() })
            }
        }
    }
}

@Composable
private fun WeedPurchaseDialog(profile: Profile, setup: WeedSetup, today: String, dismiss: () -> Unit, save: (WeedSetup) -> Unit) {
    val units = listOf(WeedUnit.GRAMS, WeedUnit.PIECES, WeedUnit.CARTRIDGES)
    var unit by rememberSaveable { mutableStateOf(setup.mainMethod.unit.takeIf { it in units } ?: WeedUnit.GRAMS) }
    var amount by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var confirmHighPrice by rememberSaveable { mutableStateOf(false) }
    val symbol = remember(profile.countryCode, profile.currencyCode) {
        runCatching { currencySymbol(profile.countryCode, profile.currencyCode) }.getOrDefault("")
    }
    DialogContent("Bought more", dismiss) {
        units.forEach { option ->
            Choice(option.many.replaceFirstChar { it.uppercase() }, unit == option) { unit = option; error = "" }
        }
        Field(when (unit) {
            WeedUnit.GRAMS -> "Amount bought (g)"
            WeedUnit.PIECES -> "Pieces bought"
            else -> "Cartridges bought"
        }, amount) { amount = it; error = "" }
        Field("Price paid (optional)", price, symbol) { price = it; error = ""; confirmHighPrice = false }
        Body("Prices you enter are used to work out what you spend and save.")
        if (confirmHighPrice) Body("That's ${profile.moneyLabel(price.amount() ?: 0.0)}. Tap Save again if that's right.")
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        Primary("Save") {
            val bought = amount.amount()?.takeIf { it > 0 }
            val paid = price.amount()
            error = when {
                bought == null -> "Enter how much you bought, as a number above 0."
                price.isNotBlank() && paid == null -> "Enter the price as a number, or leave it blank."
                else -> ""
            }
            if (error.isEmpty() && paid != null && paid > 500 && !confirmHighPrice) {
                confirmHighPrice = true
            } else if (error.isEmpty()) {
                save(setup.recordPurchase(today, minuteNow(), unit, requireNotNull(bought), paid))
            }
        }
    }
}
