package com.example.weanit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun Choice(label: String, selected: Boolean, fontFamily: FontFamily? = null, action: () -> Unit) {
    val chosen = selected
    // TalkBack announces "selected" for the chosen option instead of reading the tick mark.
    TextButton(action, Modifier.fillMaxWidth().semantics { this.selected = chosen }, colors = ButtonDefaults.textButtonColors(
        containerColor = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onPrimaryContainer
    )) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, Modifier.spoken(label), style = MaterialTheme.typography.bodyLarge.let { style ->
                if (fontFamily == null) style else style.copy(fontFamily = fontFamily)
            })
            if (selected) Text("✓", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun Onboarding(cancel: (() -> Unit)? = null, start: Habit? = null, done: (Profile) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(-1) }
    var habit by rememberSaveable { mutableStateOf(start) }
    var weedDraft by rememberSaveable { mutableStateOf(WeedDraft()) }
    val tobaccoForm = rememberTobaccoForm()
    var vapeDraft by rememberSaveable { mutableStateOf(VapeDraft()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var duration by rememberSaveable { mutableStateOf("") }
    var weeklyUnits by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf("") }
    var product by rememberSaveable { mutableStateOf("") }
    var strength by rememberSaveable { mutableStateOf("") }
    var baseline by rememberSaveable { mutableStateOf("") }
    var first by rememberSaveable { mutableStateOf("08:00") }
    var bedtime by rememberSaveable { mutableStateOf("22:30") }
    var goal by rememberSaveable { mutableStateOf(Goal.CUT_DOWN) }
    var draft by rememberSaveable { mutableStateOf(PlanDraft(Goal.CUT_DOWN, "")) }
    var date by rememberSaveable { mutableStateOf("") }
    // Alcohol has no reduction plan, so its daily goals are chosen here.
    var alcoholLimit by rememberSaveable { mutableStateOf("") }
    var alcoholGap by rememberSaveable { mutableStateOf("60") }
    var alcoholFirst by rememberSaveable { mutableStateOf("18:00") }
    var countryCode by rememberSaveable { mutableStateOf(Locale.getDefault().country) }
    var currencyCode by rememberSaveable { mutableStateOf(defaultCurrency(countryCode)) }
    val symbol = if (currencyCode.isEmpty()) "" else currencySymbol(countryCode, currencyCode)
    var weekly by rememberSaveable { mutableStateOf(false) }
    var price by rememberSaveable { mutableStateOf("") }
    var tinCount by rememberSaveable { mutableStateOf("") }
    var weekSpend by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var showNameInfo by rememberSaveable { mutableStateOf(false) }
    val start = parseTimeField(first)
    val end = parseTimeField(bedtime)
    val mg = strength.amount()
    val count = baseline.trim().toIntOrNull()
    val selected = habit ?: Habit.POUCHES
    val alcohol = selected == Habit.ALCOHOL
    val pouches = selected == Habit.POUCHES
    val vaping = selected == Habit.VAPING
    val cannabis = selected == Habit.WEED
    val baselineUnknown = vaping && baseline.isBlank()
    val planDraft = draft.copy(goal = goal, baseline = baseline,
        pouchStrength = if (vaping) vapeDraft.mg else strength.takeIf { pouches }, vaping = vaping)
    val tobacco = selected == Habit.CIGARETTES
    val unit = if (tobacco) tobaccoForm.kind.unit else selected.unit
    val units = if (tobacco) tobaccoForm.kind.units else selected.units
    val back: () -> Unit = { error = ""; if (step >= 0) step-- else cancel?.invoke() }
    BackHandler(step >= 0 || cancel != null, onBack = back)
    key(step) {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step >= 0 || cancel != null) PlainAction(if (step < 0) "Cancel" else "Back", back)
                Spacer(Modifier.weight(1f))
                Text("Wean It", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.secondary)
            }
            LinearProgressIndicator(progress = { (step + 2) / 6f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Header(
                    when (step) {
                        -1 -> "What would you like to change?"
                        0 -> "Your starting point"
                        1 -> "What's your goal?"
                        2 -> "Country and currency"
                        3 -> "Spending"
                        else -> "Your habit summary"
                    },
                    if (step == -1) "Choose a habit to set up." else selected.label
                )
                when (step) {
                    -1 -> Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        HabitCards(habit) { option ->
                            if (habit != option) {
                                product = ""; strength = ""; baseline = ""; reason = ""; duration = ""
                                price = ""; tinCount = ""; weekSpend = ""; date = ""; weekly = false
                                goal = Goal.CUT_DOWN; weeklyUnits = true
                                draft = PlanDraft(Goal.CUT_DOWN, "")
                                vapeDraft = VapeDraft()
                                weedDraft = WeedDraft()
                            }
                            habit = option
                            error = ""
                        }
                        // First run only: the Settings tab is hidden until a habit exists, so a
                        // reinstalled app needs another way to bring back a backup.
                        if (cancel == null) RestoreOnFirstRun()
                    }
                    0 -> Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { Field("First name (optional)", name) { name = it } }
                            IconButton(onClick = { showNameInfo = true },
                                modifier = Modifier.semantics { contentDescription = "Why ask for a first name?" }) {
                                Text("ⓘ", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        if (pouches) {
                            Field("Product name", product) { product = it }
                            Field("Strength per pouch (mg)", strength) { strength = it }
                        }
                        if (tobacco) TobaccoKindFields(tobaccoForm)
                        if (vaping) {
                            VapeOnboardingFields(vapeDraft) { vapeDraft = it }
                            Body("Unsure how many sessions you have? Enter your best estimate or leave it blank and log a few normal days. You can set up a plan later in Progress.")
                        }
                        if (cannabis) WeedSetupFields(weedDraft) { weedDraft = it; error = "" }
                        if (alcohol) {
                            Choice("Per week", weeklyUnits) { weeklyUnits = true }
                            Choice("Per day", !weeklyUnits) { weeklyUnits = false }
                            Field("Typical alcohol units per ${if (weeklyUnits) "week" else "day"} (whole units)", baseline) { baseline = it }
                        } else {
                            Field("Typical $units per day", baseline) { baseline = it }
                            TimeFields("Usual first $unit", first) { first = it }
                            TimeFields("Bedtime", bedtime, allowMidnight = true) { bedtime = it }
                        }
                        Field("How many months has this been a habit? (optional)", duration) { duration = it }
                    }
                    1 -> {
                        Panel {
                            Goal.entries.forEach { item ->
                                Choice(item.label, goal == item) {
                                    if (goal != item) draft = draft.copy(goal = item, customSteps = null)
                                    goal = item
                                }
                            }
                            Field("Why do you want to make this change? (optional)", reason) { reason = it }
                            if (alcohol) Body("Alcohol mode tracks your drinking. If you get withdrawal symptoms when cutting down, speak to a GP or alcohol support service before reducing or stopping.")
                        }
                        if (alcohol) Panel {
                            CenteredHeading("Your daily goals", MaterialTheme.typography.titleMedium)
                            Body("Wean It turns these into three goals each day that tick themselves as you log. You can change them later in Settings.")
                            AlcoholGoalFields(goal, alcoholLimit, alcoholGap, alcoholFirst,
                                { alcoholLimit = it; error = "" }, { alcoholGap = it; error = "" }, { alcoholFirst = it; error = "" })
                        }
                        if (!alcohol && !baselineUnknown) ReductionPlanFields(planDraft, units, editBaseline = false) {
                            draft = it
                            error = ""
                        }
                    }
                    2 -> Panel {
                        Body("Your country suggests a currency. Choose the one you use for this habit.")
                        RegionDropdown("Country", countryCode, countries) {
                            countryCode = it
                            currencyCode = defaultCurrency(it)
                            error = ""
                        }
                        RegionDropdown("Currency", currencyCode, currencies) {
                            currencyCode = it
                            error = ""
                        }
                    }
                    3 -> {
                        Panel {
                            Body("Enter amounts in $currencyCode. We'll use these to estimate savings.")
                            if (tobacco) TobaccoPackFields(tobaccoForm, symbol)
                            if (pouches) {
                                Choice("Tin price and pouch count", !weekly) { weekly = false }
                                Choice("Typical weekly spend", weekly) { weekly = true }
                            }
                            if (vaping) {
                                Field("Typical weekly spend (optional)", weekSpend, symbol) { weekSpend = it }
                                if (vapeDraft.track) {
                                    Field("Items per pack (optional)", vapeDraft.pack) { vapeDraft = vapeDraft.copy(pack = it) }
                                    Field("Price per pack (optional)", vapeDraft.price, symbol) { vapeDraft = vapeDraft.copy(price = it) }
                                }
                            } else if (!tobacco && (weekly || !pouches)) Field("Typical weekly spend", weekSpend, symbol) { weekSpend = it }
                            else if (pouches) {
                                Field("Tin price", price, symbol) { price = it }
                                Field("Pouches per tin", tinCount) { tinCount = it }
                            }
                        }
                        if (alcohol && goal == Goal.QUIT) PlanDateField("Target quit date (optional)", date, clearable = true) { date = it }
                    }
                    4 -> Panel {
                        CenteredHeading(goal.label, MaterialTheme.typography.titleLarge)
                        if (baselineUnknown) Body("Start with check-ins. Set up a plan when you know your baseline.")
                        else Body("$baseline $units per ${if (alcohol && weeklyUnits) "week" else "day"}")
                        if (goal == Goal.QUIT && date.isNotBlank()) Body("Target quit date · ${dateLabel(date)}")
                        if (!alcohol) planDraft.plan()?.let {
                            Body("Target · ${it.target} $units per day by ${dateLabel(it.end)}")
                        }
                        if (cannabis) weedDraft.method?.let { Body("Usually · ${it.label} · ${weedDraft.tracking.label}") }
                        if (duration.isNotBlank()) Body("$duration months")
                        if (reason.isNotBlank()) Body(reason.trim())
                    }
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
            Primary(if (step == 4) "Finish setup" else "Continue") {
                when (step) {
                    -1 -> if (habit != null) step++ else error = "Choose a habit to continue."
                    0 -> {
                        error = when {
                            cannabis && weedDraft.method == null -> "Choose how you usually use it."
                            cannabis && !weedDraft.valid -> "Enter how much you have as a number, or leave it blank."
                            pouches && product.isBlank() -> "Enter your pouch product."
                            pouches && mg == null -> "Enter the strength in mg."
                            vaping && (vapeDraft.product(todayDate()) == null ||
                                (vapeDraft.puffs.isNotBlank() && (vapeDraft.puffs.toIntOrNull() ?: 0) <= 0)) ->
                                "Check the vaping product details and enter valid amounts."
                            !baselineUnknown && (count == null || count !in 1..(if (vaping) 1440 else if (alcohol && weeklyUnits) 1400 else 200)) ->
                                "Enter a valid whole number of $units."
                            duration.isNotBlank() && (duration.trim().toIntOrNull() ?: 0) <= 0 -> "Enter the duration in whole months."
                            !alcohol && (start == null || end == null || start == 1440 || start == end) ->
                                "Enter valid, different times for first use and bedtime."
                            else -> ""
                        }
                        if (error.isEmpty()) step++
                    }
                    1 -> {
                        if (alcohol && alcoholGoalsFrom(goal, alcoholLimit, alcoholGap, alcoholFirst) == null) {
                            error = ALCOHOL_GOALS_ERROR
                        } else if (alcohol || baselineUnknown || planDraft.plan() != null) {
                            error = ""
                            step++
                        } else error = "Complete a valid reduction plan to continue."
                    }
                    2 -> {
                        error = when {
                            countries.none { it.first == countryCode } -> "Choose your country."
                            currencies.none { it.first == currencyCode } -> "Choose your currency."
                            else -> ""
                        }
                        if (error.isEmpty()) step++
                    }
                    3, 4 -> {
                        val tin = tinCount.trim().toIntOrNull()?.takeIf { it > 0 }
                        val baselineCount = count ?: 0
                        val weekTotal = baselineCount * if (alcohol && weeklyUnits) 1 else 7
                        val tobaccoSetup = if (tobacco) tobaccoForm.setup() else null
                        val cost = when {
                            vaping -> 0.0
                            tobacco -> tobaccoSetup?.costPerUse
                            weekly || !pouches -> weekSpend.amount()?.div(weekTotal)
                            else -> tin?.let { price.amount()?.div(it) }
                        }
                        val reductionPlan = if (alcohol) null else planDraft.plan()
                        val quitDate = if (goal == Goal.QUIT) reductionPlan?.end ?: date else ""
                        error = when {
                            vaping && (vapeDraft.product(todayDate()) == null || (weekSpend.isNotBlank() && weekSpend.amount() == null)) ->
                                "Check your stock and spending amounts."
                            !alcohol && !baselineUnknown && reductionPlan == null -> "Go back to your goal and complete the reduction plan."
                            tobacco && tobaccoSetup == null -> "Enter product names, positive pack quantities and valid prices. For rollups, enter your estimated pouch yield."
                            cost == null -> "Enter valid spending details. Enter 0 if you don’t spend anything."
                            else -> ""
                        }
                        if (error.isEmpty()) {
                            if (step == 3) step++ else done(Profile(
                                name.trim(), tobaccoSetup?.product?.name ?: if (pouches) product.trim() else selected.label, if (pouches) requireNotNull(mg) else 0.0,
                                if (alcohol && weeklyUnits) (baselineCount + 6) / 7 else baselineCount,
                                if (alcohol) 0 else requireNotNull(start),
                                if (alcohol) 1440 else bedtimeMinute(requireNotNull(end), requireNotNull(start)),
                                goal, quitDate, requireNotNull(cost),
                                habit = selected, reason = reason.trim(), durationMonths = duration.trim().toIntOrNull(),
                                weeklyUnits = count.takeIf { alcohol && weeklyUnits },
                                countryCode = countryCode, currencyCode = currencyCode, tobacco = tobaccoSetup,
                                reductionPlan = reductionPlan,
                                vape = if (vaping) VapeSetup(
                                    supply = vapeDraft.supply, device = vapeDraft.device.trim(),
                                    typicalPuffs = vapeDraft.puffs.toIntOrNull(), usualSpend = weekSpend.amount(),
                                    products = listOf(requireNotNull(vapeDraft.product(todayDate())))
                                ) else null,
                                weed = if (cannabis) weedDraft.setup(null, todayDate(), minuteNow()) else null,
                                alcoholGoals = if (alcohol) alcoholGoalsFrom(goal, alcoholLimit, alcoholGap, alcoholFirst) else null
                            ))
                        }
                    }
                }
            }
        }
    }
    if (showNameInfo) AlertDialog(
        onDismissRequest = { showNameInfo = false },
        title = { CenteredHeading("Why ask for your name?") },
        text = { Body("It personalises the greeting on Today. It’s optional and never appears on achievement coins.") },
        confirmButton = { Button(onClick = { showNameInfo = false }) { Text("Got it") } }
    )
}

@Composable
private fun HabitCards(selected: Habit?, choose: (Habit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Habit.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { habit ->
                    val active = selected == habit
                    OutlinedCard(
                        onClick = { choose(habit) },
                        modifier = Modifier.weight(1f).semantics { this.selected = active },
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(if (active) 2.dp else 1.dp,
                            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = 110.dp).padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                habit.label,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

internal fun String.amount(): Double? =
    trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 1_000_000 }

