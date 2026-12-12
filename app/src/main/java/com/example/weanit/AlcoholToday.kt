package com.example.weanit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

private enum class Glass { PINT, BOTTLE, WINE, SHOT }

private data class DrinkPreset(val name: String, val ml: Int, val abv: Double, val glass: Glass) {
    val units: Double get() = ukAlcoholUnits(ml.toDouble(), abv)
}

private val drinkPresets = listOf(
    DrinkPreset("Pint of beer or cider", 568, 4.0, Glass.PINT),
    DrinkPreset("Bottle of beer or cider", 330, 4.5, Glass.BOTTLE),
    DrinkPreset("Medium glass of wine", 175, 12.5, Glass.WINE),
    DrinkPreset("Large glass of wine", 250, 12.5, Glass.WINE),
    DrinkPreset("Bottle of wine", 750, 13.0, Glass.BOTTLE),
    DrinkPreset("Measure of spirits", 25, 40.0, Glass.SHOT)
)

internal fun ukAlcoholUnits(volumeMl: Double, abv: Double): Double = volumeMl * abv / 1000.0

private fun Double?.inputValue(): String =
    this?.toBigDecimal()?.stripTrailingZeros()?.toPlainString().orEmpty()

private fun unitNumber(units: Double): String = NumberFormat.getNumberInstance().apply {
    maximumFractionDigits = 4
}.format(units)

internal fun alcoholUnitsLabel(units: Double): String =
    "${unitNumber(units)} UK ${if (units == 1.0) "unit" else "units"}"

private fun parseUnits(value: String): Double? = value.trim().replace(',', '.').toDoubleOrNull()
    ?.takeIf { it in 0.0..9999.0 && Regex("""\d*(?:[.,]\d{1,4})?""").matches(value.trim()) }

@Composable
internal fun AlcoholToday(tracker: Tracker, today: String, save: (Day) -> Unit, craving: () -> Unit,
    reviewDate: String? = null, closeReview: (() -> Unit)? = null, review: ((String) -> Unit)? = null,
    setGoals: ((AlcoholGoals) -> Unit)? = null
) {
    val profile = requireNotNull(tracker.profile)
    // Yesterday stays open after midnight until the user finishes it, as for every habit.
    val carried = if (reviewDate == null) tracker.carriedOverDay(today) else null
    val current = carried ?: today
    val pending = tracker.pendingDay(current)
    var catchingUp by rememberSaveable(today) { mutableStateOf(false) }
    val date = reviewDate ?: current
    val day = tracker.days[date] ?: Day(date, cap = 0, spacing = 0, bedtime = 1440, first = 0)
    var guide by rememberSaveable(date) { mutableStateOf(false) }
    var editor by rememberSaveable(date) { mutableStateOf(false) }
    var editingIndex by rememberSaveable(date) { mutableIntStateOf(-1) }
    var name by rememberSaveable(date) { mutableStateOf("") }
    var units by rememberSaveable(date) { mutableStateOf("") }
    var calculate by rememberSaveable(date) { mutableStateOf(true) }
    var volume by rememberSaveable(date) { mutableStateOf("") }
    var abv by rememberSaveable(date) { mutableStateOf("") }
    var mixedDrink by rememberSaveable(date) { mutableStateOf(false) }
    var pour by rememberSaveable(date) { mutableStateOf("") }
    val volumeMl = parseUnits(volume)?.takeIf { it > 0 }
    val strength = parseUnits(abv)?.takeIf { it > 0 && it <= 100 }
    val pourMl = parseUnits(pour)?.takeIf { it > 0 && volumeMl != null && it <= volumeMl }
    val alcoholMl = if (mixedDrink) pourMl else volumeMl
    val calculatedUnits = if (alcoholMl != null && strength != null) ukAlcoholUnits(alcoholMl, strength) else null
    val nextDate = shiftDate(date, 1)
    var afterMidnight by rememberSaveable(date) { mutableStateOf(false) }
    var time by rememberSaveable(date) { mutableStateOf(timeLabel(minuteNow())) }
    var rough by rememberSaveable(date, day.recordedAlcoholUnits) {
        mutableStateOf(if (day.status == DayStatus.ROUGH) day.recordedAlcoholUnits.toString() else "")
    }
    var error by rememberSaveable(date) { mutableStateOf("") }

    fun openEditor(index: Int, drink: DrinkLog?) {
        editingIndex = index
        name = drink?.name.orEmpty()
        units = drink?.units.inputValue()
        calculate = drink == null || drink.abv != null
        volume = drink?.volumeMl.inputValue()
        abv = drink?.abv.inputValue()
        mixedDrink = drink?.alcoholicPourMl != null
        pour = drink?.alcoholicPourMl.inputValue()
        // New drinks while yesterday is still open default to after midnight; untick for last evening.
        afterMidnight = if (index >= 0 && drink != null) drink.minute >= 1440 else date == carried
        time = timeLabel((drink?.minute ?: minuteNow()) % 1440)
        error = ""
        guide = false
        editor = true
    }

    var deleting by rememberSaveable(date) { mutableStateOf<Int?>(null) }
    DeleteEntryConfirmation(deleting, dismiss = { deleting = null }) { index ->
        save(day.deleteEntry(Habit.ALCOHOL, index))
    }
    BackHandler(guide) { guide = false }
    if (guide) {
        DrinkGuide(back = { guide = false }) { preset ->
            openEditor(-1, preset?.let { DrinkLog(it.name, minuteNow(), it.units, it.ml.toDouble(), it.abv) })
        }
        return
    }

    Screen {
        Header(if (reviewDate == null) "Today" else "Add to finished day", dateLabel(date))
        if (reviewDate == null) {
            Secondary("I've got a craving", craving)
            FinishedDayLinks(tracker, date, today, review)
            if (day.status == DayStatus.OPEN) TodayGoals(tracker, day, today, setGoals)
        }
        closeReview?.let { Secondary("Back to daily review", it) }
        if (date == carried) CarriedOverPanel(date, alcoholUnitsLabel(day.usageTotal ?: 0.0)) { save(day.finish()) }
        Panel {
            CenteredHeading("Alcohol check-in", MaterialTheme.typography.titleLarge)
            if (profile.reason.isNotEmpty()) Body(profile.reason)
            Text(alcoholUnitsLabel(day.usageTotal ?: 0.0), style = MaterialTheme.typography.headlineMedium)
            if (day.recordedAlcoholUnits > 0) {
                Body("${alcoholUnitsLabel(day.recordedAlcoholUnits)} from a previously recorded total.")
            }
            if (date == today && tracker.days[date] == null) Secondary("Start the Day") { save(day) }
            Primary(if (day.recordedAlcoholUnits > 0) "Log an additional drink" else "Log a drink") { guide = true }
            when (day.status) {
                DayStatus.OPEN -> Secondary(if (date == current) "Finish check-in" else "Save check-in") {
                    error = ""
                    save(day.finish())
                }
                DayStatus.FINISHED -> Body("Check-in complete")
                DayStatus.ROUGH -> Body("Daily total saved")
                DayStatus.UNLOGGED -> Body("Day marked unlogged")
            }
            if (error.isNotEmpty() && !editor) Text(error, color = MaterialTheme.colorScheme.error)
        }

        if (day.drinks.isNotEmpty()) {
            Panel {
                CenteredHeading("Drinks logged", MaterialTheme.typography.titleLarge)
                day.drinks.withIndex().sortedBy { it.value.minute }.forEach { (index, drink) ->
                    HorizontalDivider()
                    Text(bedtimeLabel(drink.minute, tracker.clockFormat), style = MaterialTheme.typography.titleMedium)
                    drink.volumeMl?.let { Body("${unitNumber(it)} ml") }
                    Body("${drink.name} · ${alcoholUnitsLabel(drink.units)}")
                    LoggedEntryActions(
                        editTime = { openEditor(index, drink) },
                        delete = { deleting = index }
                    )
                }
            }
        }
        if (reviewDate == null && day.status == DayStatus.OPEN) DailyWellbeing(day, Habit.ALCOHOL) { save(it) }
        if (reviewDate == null && pending != null) {
            Secondary(if (catchingUp) "Hide missed day" else "Fill in a missed day (${dateLabel(pending)})") {
                catchingUp = !catchingUp
            }
            if (catchingUp) key(pending) {
                MissedDayEditor(
                    profile, tracker.days[pending] ?: Day(pending, cap = 0, spacing = 0, bedtime = 1440, first = 0),
                    "You didn't finish ${dateLabel(pending)}",
                    "Tell us what happened and the day will be saved and closed.", save
                )
            }
        }
    }

    if (editor) {
        AlertDialog(
            onDismissRequest = { editor = false; error = "" },
            title = { CenteredHeading(if (editingIndex < 0) "Drink details" else "Edit drink") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeFields("Time you drank it", time) { time = it; error = "" }
                    if (nextDate <= today) Choice("After midnight (${dateLabel(nextDate)})", afterMidnight) {
                        afterMidnight = !afterMidnight
                        error = ""
                    }
                    Field("Drink name (optional)", name) { name = it }
                    Choice("Calculate from volume and ABV", calculate) { calculate = true; error = "" }
                    Choice("Enter known UK units", !calculate) { calculate = false; error = "" }
                    DecimalUnitsField(if (calculate) "Total drink (ml)" else "Total drink (ml, optional)", volume) {
                        volume = it
                        error = ""
                    }
                    if (calculate) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(mixedDrink, { mixedDrink = it; error = "" })
                            Text("Contains a non-alcoholic mixer")
                        }
                        if (mixedDrink) {
                            Body("Enter the alcoholic pour and its ABV. Include the mixer in the total drink volume.")
                            DecimalUnitsField("Alcoholic pour (ml)", pour) { pour = it; error = "" }
                        }
                        DecimalUnitsField(if (mixedDrink) "Alcoholic pour ABV (%)" else "Drink ABV (%)", abv) {
                            abv = it
                            error = ""
                        }
                        calculatedUnits?.let {
                            Text("Calculated: ${alcoholUnitsLabel(it)}", style = MaterialTheme.typography.titleMedium)
                        }
                    } else {
                        DecimalUnitsField("UK alcohol units", units) { units = it; error = "" }
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)

                }
            },
            confirmButton = {
                Button({
                    val amount = if (calculate) calculatedUnits else parseUnits(units)
                    val minute = parseTimeField(time)
                    when {
                        (calculate || volume.isNotBlank()) && volumeMl == null ->
                            error = "Enter a total drink volume greater than 0 and up to 9999 ml."
                        calculate && mixedDrink && pourMl == null ->
                            error = "Enter an alcoholic pour greater than 0 and no larger than the total drink."
                        calculate && strength == null -> error = "Enter an ABV greater than 0 and up to 100%."
                        amount == null || amount <= 0 -> error = "Enter more than 0 and up to 9999 UK units."
                        minute == null -> error = "Enter a valid time."
                        (date == today || afterMidnight && nextDate == today) && minute > minuteNow() -> error = "Enter a time that has already passed."
                        else -> {
                            val drink = DrinkLog(
                                name.trim().ifEmpty { "Drink" },
                                minute + if (afterMidnight && nextDate <= today) 1440 else 0,
                                amount,
                                volumeMl,
                                strength.takeIf { calculate },
                                pourMl.takeIf { calculate && mixedDrink }
                            )
                            val drinks = day.drinks.toMutableList()
                            if (editingIndex < 0) drinks.add(drink) else drinks[editingIndex] = drink
                            val status = when (day.status) {
                                // A rough day stays rough: a remembered drink adds to its rough total.
                                DayStatus.ROUGH -> DayStatus.ROUGH
                                DayStatus.UNLOGGED -> DayStatus.OPEN
                                else -> day.status
                            }
                            save(day.copy(status = status, drinks = drinks, alcoholTotal =
                                day.alcoholTotal ?: day.rough?.toDouble()))
                            editor = false
                            error = ""
                        }
                    }
                }) { Text("Save drink") }
            },
            dismissButton = { Button({ editor = false; error = "" }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DecimalUnitsField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

/** The unit measurer as a look-only guide, e.g. for working out a rough total for a missed day. */
@Composable
internal fun AlcoholUnitGuide(back: () -> Unit, backLabel: String) = DrinkGuide(back, backLabel)

/**
 * Typical drinks and their UK units. With [choose] the user picks a drink to log; without it the guide is
 * look-only, for working out a rough total by hand.
 */
@Composable
private fun DrinkGuide(back: () -> Unit, backLabel: String = "Back to check-in", choose: ((DrinkPreset?) -> Unit)? = null) {
    Screen {
        if (choose == null) PlainAction("Back", back)
        Header("Alcohol unit measurer",
            if (choose == null) "A guide to typical drinks, to help you work out a rough total."
            else "Choose a drink to add it to your check-in.")
        Body("These estimates use UK units. Check your drink’s volume and strength and adjust the units if they differ.")
        drinkPresets.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { preset ->
                    Surface(
                        modifier = Modifier.weight(1f).fillMaxHeight().then(
                            if (choose != null) Modifier.clickable(onClickLabel = "add this drink") { choose(preset) }
                            // a11y: look-only card, read as one item
                            else Modifier.semantics(mergeDescendants = true) {}
                        ),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DrinkIcon(preset.glass)
                            Text(preset.name, style = MaterialTheme.typography.titleSmall)
                            Body("${preset.ml} ml · ${unitNumber(preset.abv)}% ABV")
                            Text(alcoholUnitsLabel(preset.units), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        if (choose != null) Primary("Add a drink manually") { choose(null) }
        Secondary(backLabel, back)
    }
}

@Composable
private fun DrinkIcon(glass: Glass) {
    val tint = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.onSurface
    // a11y: decorative, the drink name is read beside it
    Canvas(Modifier.size(52.dp)) {
        val w = size.width
        val h = size.height
        when (glass) {
            Glass.BOTTLE -> {
                drawRoundRect(tint, Offset(w * .25f, h * .35f), Size(w * .5f, h * .6f), CornerRadius(w * .13f))
                drawRoundRect(tint, Offset(w * .39f, h * .07f), Size(w * .22f, h * .5f), CornerRadius(w * .04f))
            }
            Glass.WINE -> {
                drawPath(Path().apply {
                    moveTo(w * .29f, h * .38f)
                    lineTo(w * .71f, h * .38f)
                    cubicTo(w * .69f, h * .52f, w * .62f, h * .61f, w * .5f, h * .61f)
                    cubicTo(w * .38f, h * .61f, w * .31f, h * .52f, w * .29f, h * .38f)
                    close()
                }, tint)
                drawPath(Path().apply {
                    moveTo(w * .24f, h * .12f)
                    lineTo(w * .76f, h * .12f)
                    cubicTo(w * .74f, h * .44f, w * .7f, h * .64f, w * .5f, h * .64f)
                    cubicTo(w * .3f, h * .64f, w * .26f, h * .44f, w * .24f, h * .12f)
                    close()
                    moveTo(w * .5f, h * .64f)
                    lineTo(w * .5f, h * .91f)
                    moveTo(w * .3f, h * .91f)
                    lineTo(w * .7f, h * .91f)
                }, outline, style = Stroke(width = w * .04f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Glass.PINT, Glass.SHOT -> {
                val top = if (glass == Glass.PINT) .12f else .46f
                drawPath(Path().apply {
                    moveTo(w * .17f, h * top)
                    lineTo(w * .83f, h * top)
                    lineTo(w * .71f, h * .93f)
                    lineTo(w * .29f, h * .93f)
                    close()
                }, tint)
            }
        }
    }
}

