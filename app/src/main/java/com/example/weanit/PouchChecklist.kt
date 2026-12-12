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
    var name by rememberSaveable { mutableStateOf(data.products.first().name) }
    var strength by rememberSaveable { mutableStateOf(data.products.first().mg.toString()) }
    var stock by rememberSaveable { mutableStateOf(data.remaining(data.products.first())?.coerceAtLeast(0)?.toString().orEmpty()) }
    var error by rememberSaveable { mutableStateOf(false) }
    DialogContent("Pouch and stock settings", dismiss) {
        data.products.forEach { product ->
            PlainAction("${product.name} · ${pouchMg(product.mg)}") {
                name = product.name
                strength = product.mg.toString()
                stock = data.remaining(product)?.coerceAtLeast(0)?.toString().orEmpty()
                error = false
            }
        }
        Field("Product name", name) { name = it }
        Field("Strength per pouch (mg)", strength) { strength = it }
        Field("Pouches remaining now", stock) { stock = it }
        if (error) Body("Enter a product name, a valid strength and a whole stock count, or leave stock blank.")
        Primary("Save product and stock") {
            val mg = strength.trim().replace(',', '.').toDoubleOrNull()
            val remaining = stock.trim().toIntOrNull()
            error = name.isBlank() || mg == null || mg !in 0.0..1000.0 ||
                (stock.isNotBlank() && (remaining == null || remaining !in 0..99999))
            if (!error && mg != null) {
                val productName = name.trim()
                val used = data.used.count { it.name == productName && it.mg == mg }
                val product = PouchProduct(productName, mg, remaining?.plus(used))
                val index = data.products.indexOfFirst { it.name == productName && it.mg == mg }
                val products = data.products.toMutableList()
                if (index < 0) products.add(product) else products[index] = product
                save(data.copy(products = products))
            }
        }
    }
}


