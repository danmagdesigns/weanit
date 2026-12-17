package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

internal fun pouchMg(mg: Double): String = "${NumberFormat.getNumberInstance().format(mg)} mg"

@Composable
internal fun PouchSummary(
    day: Day, data: PouchCheckIn, clock: ClockFormat, editPlan: () -> Unit, editStock: () -> Unit,
    setTarget: (Int) -> Unit
) {
    val stock = data.products.map(data::remaining)
    val knownStock = stock.filterNotNull()
    Panel {
        SummaryFigures(listOf(
            SummaryValue("Taken", "${day.actual.size}/${day.cap}", announce = true),
            SummaryValue("Nicotine", pouchMg(data.used.sumOf { it.mg })),
            SummaryValue("Stock left", if (knownStock.isEmpty()) "—" else "${knownStock.sumOf { it.coerceAtLeast(0) }}${if (null in stock) "+" else ""}")
        ))
        LinearProgressIndicator(
            progress = { (day.actual.size.toFloat() / day.cap.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
        if (day.actual.size > day.cap) Body("Over today’s cap")
        if (day.status == DayStatus.FINISHED) Body("Day finished")
        data.products.forEachIndexed { index, product ->
            Body("${product.name} · ${stock[index]?.let { "${it.coerceAtLeast(0)} remaining" } ?: "Stock unknown"}")
        }
        Primary("Pouch and stock settings", editStock)
        HorizontalDivider()
        SummaryFigures(listOf(
            SummaryValue("First suggested time", bedtimeLabel(day.first, clock), small = true),
            SummaryValue("Expected bedtime", bedtimeLabel(day.bedtime, clock), small = true)
        ))
        if (day.status == DayStatus.OPEN) {
            DailyTargetChips(day, setTarget)
            Secondary("Edit today's plan", editPlan)
        }
    }
}

/** Cap -1 / same / +1 buttons, shared by every habit that uses the Today screen. */
@Composable
internal fun DailyTargetChips(day: Day, setTarget: (Int) -> Unit) {
    val options = (listOf(day.cap - 1, day.cap, day.cap + 1)).filter { it in 0..200 }
    val fixed = day.slots.count { day.manual || it.type != SlotType.FLEXIBLE }
    val chips = @Composable {
        options.forEach { target ->
            FilterChip(
                modifier = Modifier.semantics { contentDescription = "Daily target $target" },
                selected = target == day.cap,
                onClick = { if (target != day.cap) setTarget(target) },
                enabled = target == day.cap || target >= day.actual.size + fixed,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                ),
                label = { Text(target.toString()) }
            )
        }
    }
    if (isLargeText()) {
        // Large text: the label gets its own line so the buttons never run off the edge.
        Text("Daily target", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { chips() }
    } else Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("Daily target", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        chips()
    }
}

@Composable
internal fun PouchStockDialog(data: PouchCheckIn, dismiss: () -> Unit, save: (PouchCheckIn) -> Unit) {
    // The pouch being edited. Save changes it in place, so an old name never stays behind.
    var editing by rememberSaveable { mutableStateOf(0) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val current = data.products.getOrElse(editing) { data.products.first() }
    var name by rememberSaveable { mutableStateOf(current.name) }
    var strength by rememberSaveable { mutableStateOf(current.mg.toString()) }
    var stock by rememberSaveable { mutableStateOf(data.remaining(current)?.coerceAtLeast(0)?.toString().orEmpty()) }
    var error by rememberSaveable { mutableStateOf(false) }
    /** Checks the fields and passes the cleaned values on, or shows the error. */
    fun submit(apply: (String, Double, Int?) -> PouchCheckIn) {
        val mg = strength.trim().replace(',', '.').toDoubleOrNull()
        val remaining = stock.trim().toIntOrNull()
        error = name.isBlank() || mg == null || mg !in 0.0..1000.0 ||
            (stock.isNotBlank() && (remaining == null || remaining !in 0..99999))
        if (!error && mg != null) save(apply(name.trim(), mg, remaining))
    }
    if (confirmingDelete) {
        val moveTo = data.products.filterIndexed { i, _ -> i != editing }.first()
        val logged = data.usedCount(current)
        DialogContent("Delete ${current.name}?", { confirmingDelete = false }) {
            if (logged > 0) Body("Today's $logged logged ${if (logged == 1) "pouch" else "pouches"} will change to ${moveTo.name}.")
            Primary("Delete") { save(data.removeProduct(editing)) }
            Secondary("Cancel") { confirmingDelete = false }
        }
        return
    }
    DialogContent("Pouch and stock settings", dismiss) {
        if (data.products.size > 1) {
            Body("Tap a pouch to edit it.")
            data.products.forEachIndexed { index, product ->
                Choice("${product.name} · ${pouchMg(product.mg)}", index == editing) {
                    editing = index
                    name = product.name
                    strength = product.mg.toString()
                    stock = data.remaining(product)?.coerceAtLeast(0)?.toString().orEmpty()
                    error = false
                }
            }
        }
        Field("Pouch name", name) { name = it }
        Field("Strength per pouch (mg)", strength) { strength = it }
        Field("Pouches left", stock) { stock = it }
        if (error) Body("Enter a name, a strength in mg, and a whole number of pouches (or leave it blank).")
        Primary("Save changes") { submit { n, mg, left -> data.replaceProduct(editing, n, mg, left) } }
        Secondary("Add as a new pouch") { submit { n, mg, left -> data.addProduct(n, mg, left) } }
        if (data.products.size > 1) Secondary("Delete this pouch") { confirmingDelete = true }
    }
}
