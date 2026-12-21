package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

/** Ways of measuring water. [ml] is how much one of the unit holds; bottles use the size the user sets. */
internal enum class WaterUnit(val key: String, val label: String, val one: String, val many: String, val ml: Double) {
    MILLILITRES("ml", "Millilitres (ml)", "ml", "ml", 1.0),
    LITRES("litres", "Litres", "litre", "litres", 1000.0),
    PINTS("pints", "Pints (568 ml)", "pint", "pints", 568.261),
    GLASSES("glasses", "Glasses (250 ml)", "glass", "glasses", 250.0),
    BOTTLES("bottles", "Water bottles (your size)", "bottle", "bottles", 0.0);

    fun mlPer(bottleMl: Int): Double = if (this == BOTTLES) bottleMl.toDouble() else ml
}

/** The biggest amount accepted in one go, so a typo like 5000 pints is caught. */
internal const val MAX_WATER_ML_PER_LOG = 10_000.0
internal const val MAX_GUM_PER_LOG = 20
internal val BOTTLE_SIZE_RANGE = 100..3000

/** A number in plain form: no trailing ".0", at most one decimal place. */
internal fun plainNumber(value: Double): String {
    val rounded = Math.round(value * 10) / 10.0
    return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else String.format(Locale.UK, "%.1f", rounded)
}

/** Reads a typed amount. Accepts a comma as the decimal point too. Null when it isn't a usable number. */
internal fun parseAmount(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }

/**
 * Water in the user's chosen unit, such as "15 pints", "1.5 litres" or "6 bottles (3 litres)".
 * Millilitres switch to litres from 1000 ml so big totals stay readable.
 */
internal fun waterLabel(ml: Double, unit: WaterUnit, bottleMl: Int): String {
    fun litres(value: Double) = "${plainNumber(value / 1000)} ${if (value == 1000.0) "litre" else "litres"}"
    return when (unit) {
        WaterUnit.MILLILITRES -> if (ml >= 1000) litres(ml) else "${plainNumber(ml)} ml"
        WaterUnit.LITRES -> litres(ml)
        else -> {
            val count = ml / unit.mlPer(bottleMl)
            val name = if (plainNumber(count) == "1") unit.one else unit.many
            val extra = if (unit == WaterUnit.BOTTLES || unit == WaterUnit.GLASSES) {
                " (${if (ml >= 1000) litres(ml) else "${plainNumber(ml)} ml"})"
            } else ""
            "${plainNumber(count)} $name$extra"
        }
    }
}

internal fun gumLabel(pieces: Int): String = if (pieces == 1) "1 piece" else "$pieces pieces"

/** Keeps only digits and one decimal point, so the box can only hold a number. */
private fun numberOnly(text: String, decimals: Boolean): String {
    val cleaned = text.replace(',', '.').filter { it.isDigit() || (decimals && it == '.') }
    val firstDot = cleaned.indexOf('.')
    val oneDot = if (firstDot < 0) cleaned else cleaned.substring(0, firstDot + 1) + cleaned.substring(firstDot + 1).replace(".", "")
    return oneDot.take(7)
}

/** Today's total of one tool for this habit, for the "Today so far" line. */
private fun todaysUse(logs: List<ActivityLog>, habit: String, kind: ActivityKind): ToolUse? {
    val today = todayDate()
    return toolUsage(logs, today, today, setOf(habit)).firstOrNull { it.kind == kind }
}

/** A short example under "Measured in", so it's clear what number to type. */
internal fun waterUnitHelp(unit: WaterUnit, bottleMl: Int): String = when (unit) {
    WaterUnit.MILLILITRES -> "Type the amount in ml. If you drank a 330 ml glass, type 330 in the amount box below."
    WaterUnit.LITRES -> "If you drank 1 litre of water, type 1 in the amount box below. For half a litre, type 0.5."
    WaterUnit.PINTS -> "If you drank 1 pint of water, type 1 in the amount box below. For half a pint, type 0.5."
    WaterUnit.GLASSES -> "One glass counts as 250 ml. If you drank 2 glasses of water, type 2 in the amount box below."
    WaterUnit.BOTTLES -> "Each bottle counts as $bottleMl ml. If you drank a whole bottle, type 1 in the amount box below. For half a bottle, type 0.5."
}

private fun dateOf(timestamp: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(java.util.Date(timestamp))

private fun minuteOf(timestamp: Long): Int {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
    return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
}

/** The same day as [timestamp], at [minute] past midnight. */
private fun atMinute(timestamp: Long, minute: Int): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = timestamp
    set(java.util.Calendar.HOUR_OF_DAY, minute / 60)
    set(java.util.Calendar.MINUTE, minute % 60)
    set(java.util.Calendar.SECOND, 0)
    set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis

private fun timeField(timestamp: Long): String {
    val minute = minuteOf(timestamp)
    return "%02d:%02d".format(Locale.ROOT, minute / 60, minute % 60)
}

/**
 * Reads the time typed while editing a log, on the log's own day. Returns the new timestamp, or an
 * error message when the time is missing or hasn't happened yet.
 */
private fun editedTime(original: Long, time: String): Pair<Long?, String> {
    val minute = parseTimeField(time) ?: return null to "Choose the time."
    val stamp = atMinute(original, minute.coerceAtMost(23 * 60 + 59))
    return if (stamp > System.currentTimeMillis()) null to "That time hasn't happened yet." else stamp to ""
}

/**
 * The saved logs for one tool, newest first: today's straight away, earlier days behind a button.
 * Each has its time and Edit and Delete buttons.
 */
@Composable
private fun ToolLogList(
    title: String, logs: List<ActivityLog>, label: (ActivityLog) -> String,
    edit: (ActivityLog) -> Unit, delete: (ActivityLog) -> Unit
) {
    if (logs.isEmpty()) return
    val clock = LocalClockFormat.current
    val today = todayDate()
    var showEarlier by rememberSaveable { mutableStateOf(false) }
    val (todays, earlier) = logs.partition { dateOf(it.timestamp) == today }
    @Composable
    fun LogRow(log: ActivityLog) {
        Text("${timeLabel(minuteOf(log.timestamp), clock)} · ${label(log)}", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ edit(log) }) { Text("Edit") }
            OutlinedButton({ delete(log) }) { Text("Delete") }
        }
    }
    Panel {
        CenteredHeading(title, MaterialTheme.typography.titleMedium)
        if (todays.isEmpty()) Body("Nothing logged today yet.")
        else { Body("Today"); todays.forEach { LogRow(it) } }
        if (earlier.isNotEmpty()) {
            ExpandButton("Earlier days", showEarlier) { showEarlier = !showEarlier }
            if (showEarlier) earlier.groupBy { dateOf(it.timestamp) }.forEach { (date, dayLogs) ->
                Body(dateLabel(date))
                dayLogs.forEach { LogRow(it) }
            }
        }
    }
}

@Composable
private fun ConfirmDelete(what: String, dismiss: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Delete this $what log?") },
        text = { Text("It will be removed from your craving history and reports. This can't be undone.") },
        confirmButton = { Button(delete) { Text("Delete") } },
        dismissButton = { OutlinedButton(dismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun WaterTool(profile: Profile, saved: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    var amount by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(store.waterUnit) }
    var bottle by rememberSaveable { mutableStateOf(store.bottleMl.toString()) }
    var choosing by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var savedId by rememberSaveable { mutableStateOf<String?>(null) }
    // The log being changed, and its time, while editing.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var time by rememberSaveable { mutableStateOf("") }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    val logs = remember(store, version) { store.logs().filter { it.kind == ActivityKind.WATER && it.habit == profile.habitName } }
    val today = remember(logs) { todaysUse(logs, profile.habitName, ActivityKind.WATER) }
    val editing = logs.firstOrNull { it.id == editingId }
    fun unitOf(log: ActivityLog) = WaterUnit.entries.firstOrNull { it.key == log.waterUnitKey } ?: unit
    fun labelOf(log: ActivityLog) = waterLabel(log.waterMl, unitOf(log), log.bottleSizeMl ?: store.bottleMl)

    if (editing != null) Text("Change your ${timeLabel(minuteOf(editing.timestamp), LocalClockFormat.current)} log",
        style = MaterialTheme.typography.titleMedium)
    else Body("How much did you drink, or are you drinking now?")
    Box {
        OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) { Text("Measured in: ${unit.label}  ▾") }
        DropdownMenu(choosing, { choosing = false }) {
            WaterUnit.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${if (option == unit) "✓ " else ""}${option.label}") },
                    onClick = { unit = option; choosing = false; error = "" }
                )
            }
        }
    }
    if (unit == WaterUnit.BOTTLES) {
        OutlinedTextField(
            bottle, { bottle = numberOnly(it, decimals = false); error = "" }, Modifier.fillMaxWidth(),
            label = { Text("Your bottle holds (ml)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
    }
    Text(waterUnitHelp(unit, bottle.toIntOrNull()?.takeIf { it in BOTTLE_SIZE_RANGE } ?: store.bottleMl),
        style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(
        amount, { amount = numberOnly(it, decimals = true); error = "" }, Modifier.fillMaxWidth(),
        label = { Text("Amount") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
    if (editing != null) TimeFields("Time you drank it", time) { time = it; error = "" }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    Primary(if (editing != null) "Save changes" else "Log water") {
        val value = parseAmount(amount)
        val bottleMl = bottle.toIntOrNull()
        val size = bottleMl ?: store.bottleMl
        val newTime = editing?.let { editedTime(it.timestamp, time) }
        when {
            value == null -> error = "Type how much you drank, as a number."
            unit == WaterUnit.BOTTLES && (bottleMl == null || bottleMl !in BOTTLE_SIZE_RANGE) ->
                error = "Type your bottle size in ml, between ${BOTTLE_SIZE_RANGE.first} and ${BOTTLE_SIZE_RANGE.last}."
            value * unit.mlPer(size) > MAX_WATER_ML_PER_LOG ->
                error = "That's more than 10 litres in one go. Please check the amount."
            newTime != null && newTime.first == null -> error = newTime.second
            else -> {
                val ml = value * unit.mlPer(size)
                store.waterUnit = unit
                if (unit == WaterUnit.BOTTLES) store.bottleMl = size
                val bottleUsed = if (unit == WaterUnit.BOTTLES) size else null
                if (editing != null) {
                    store.update(editing.id, editing.copy(
                        timestamp = requireNotNull(newTime?.first), waterMl = ml,
                        waterUnitKey = unit.key, bottleSizeMl = bottleUsed
                    ))
                    confirmation = "Changes saved."
                    editingId = null
                } else {
                    savedId = store.save(ActivityLog(
                        timestamp = System.currentTimeMillis(), habit = profile.habitName, kind = ActivityKind.WATER,
                        rating = null, millis = 0L, waterMl = ml, waterUnitKey = unit.key, bottleSizeMl = bottleUsed
                    ))
                    confirmation = "Logged ${waterLabel(ml, unit, size)} of water."
                    saved()
                }
                amount = ""
                version++
            }
        }
    }
    if (editing != null) Secondary("Cancel changes") { editingId = null; amount = ""; error = "" }
    if (confirmation.isNotEmpty()) Text(confirmation, style = MaterialTheme.typography.titleMedium)
    // While a log is being changed only the form shows, so it stays in view.
    if (editing == null) {
        today?.let { Body("Today so far: ${waterLabel(it.waterMl, unit, bottle.toIntOrNull() ?: store.bottleMl)}") }
        ToolLogList("Your water logs", logs, ::labelOf, edit = { log ->
            val logUnit = unitOf(log)
            val size = log.bottleSizeMl ?: store.bottleMl
            unit = logUnit
            bottle = size.toString()
            amount = plainNumber(log.waterMl / logUnit.mlPer(size))
            time = timeField(log.timestamp)
            error = ""
            confirmation = ""
            editingId = log.id
        }, delete = { deletingId = it.id })
    }
    deletingId?.let { id ->
        ConfirmDelete("water", dismiss = { deletingId = null }) {
            store.delete(id)
            deletingId = null
            confirmation = "Water log deleted."
            version++
        }
    }
    savedId?.let { id ->
        GameUrgeRating(dismiss = { savedId = null }, skip = { savedId = null }) { rating ->
            store.setRating(id, rating)
            savedId = null
        }
    }
}

@Composable
internal fun GumTool(profile: Profile, saved: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    var pieces by rememberSaveable { mutableStateOf("1") }
    var error by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var savedId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var time by rememberSaveable { mutableStateOf("") }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    val logs = remember(store, version) { store.logs().filter { it.kind == ActivityKind.GUM && it.habit == profile.habitName } }
    val today = remember(logs) { todaysUse(logs, profile.habitName, ActivityKind.GUM) }
    val editing = logs.firstOrNull { it.id == editingId }

    if (editing != null) Text("Change your ${timeLabel(minuteOf(editing.timestamp), LocalClockFormat.current)} log",
        style = MaterialTheme.typography.titleMedium)
    else Body("How many pieces have you had?")
    OutlinedTextField(
        pieces, { pieces = numberOnly(it, decimals = false); error = "" }, Modifier.fillMaxWidth(),
        label = { Text("Pieces of gum") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
    if (editing != null) TimeFields("Time you had it", time) { time = it; error = "" }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    Primary(if (editing != null) "Save changes" else "Log gum") {
        val count = pieces.toIntOrNull()
        val newTime = editing?.let { editedTime(it.timestamp, time) }
        when {
            count == null || count < 1 -> error = "Type how many pieces, as a whole number."
            count > MAX_GUM_PER_LOG -> error = "That's more than $MAX_GUM_PER_LOG pieces in one go. Please check the number."
            newTime != null && newTime.first == null -> error = newTime.second
            else -> {
                if (editing != null) {
                    store.update(editing.id, editing.copy(timestamp = requireNotNull(newTime?.first), gumPieces = count))
                    confirmation = "Changes saved."
                    editingId = null
                } else {
                    savedId = store.save(ActivityLog(
                        timestamp = System.currentTimeMillis(), habit = profile.habitName, kind = ActivityKind.GUM,
                        rating = null, millis = 0L, gumPieces = count
                    ))
                    confirmation = "Logged ${gumLabel(count)} of gum."
                    saved()
                }
                pieces = "1"
                version++
            }
        }
    }
    if (editing != null) Secondary("Cancel changes") { editingId = null; pieces = "1"; error = "" }
    if (confirmation.isNotEmpty()) Text(confirmation, style = MaterialTheme.typography.titleMedium)
    if (editing == null) {
        today?.let { Body("Today so far: ${gumLabel(it.gumPieces)}") }
        ToolLogList("Your gum logs", logs, { gumLabel(it.gumPieces) }, edit = { log ->
            pieces = log.gumPieces.toString()
            time = timeField(log.timestamp)
            error = ""
            confirmation = ""
            editingId = log.id
        }, delete = { deletingId = it.id })
    }
    deletingId?.let { id ->
        ConfirmDelete("gum", dismiss = { deletingId = null }) {
            store.delete(id)
            deletingId = null
            confirmation = "Gum log deleted."
            version++
        }
    }
    savedId?.let { id ->
        GameUrgeRating(dismiss = { savedId = null }, skip = { savedId = null }) { rating ->
            store.setRating(id, rating)
            savedId = null
        }
    }
}

/** One line per craving tool for a report, such as "Walking · 1 hr 10 mins" or "Water · 15 pints". */
internal fun ToolUse.reportLine(unit: WaterUnit, bottleMl: Int): String = "${kind.title} · " + when (kind) {
    ActivityKind.WATER -> waterLabel(waterMl, unit, bottleMl)
    ActivityKind.GUM -> gumLabel(gumPieces)
    else -> toolTimeLabel(millis)
}

/** The "Craving tools used" box for the daily review and weekly reports. Shows nothing when no tools were used. */
@Composable
internal fun CravingToolsPanel(uses: List<ToolUse>) {
    if (uses.isEmpty()) return
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    Panel {
        CenteredHeading("Craving tools used", MaterialTheme.typography.titleMedium)
        uses.forEach { Body(it.reportLine(store.waterUnit, store.bottleMl)) }
    }
}
