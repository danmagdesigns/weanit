package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun regionLocale(code: String) = Locale.Builder().setLanguage("en").setRegion(code).build()

internal val countries by lazy {
    Locale.getISOCountries().map { it to regionLocale(it).getDisplayCountry(Locale.ENGLISH) }
        .sortedBy { it.second }
}

internal val currencies by lazy {
    Currency.getAvailableCurrencies().map { it.currencyCode to "${it.currencyCode} · ${it.getDisplayName(Locale.ENGLISH)}" }
        .sortedBy { it.first }
}

internal fun defaultCurrency(country: String): String =
    runCatching { Currency.getInstance(regionLocale(country))?.currencyCode }.getOrNull().orEmpty()

internal fun currencySymbol(country: String, code: String): String =
    Currency.getInstance(code).getSymbol(regionLocale(country))

internal fun Profile.moneyLabel(amount: Double): String {
    val currency = runCatching { Currency.getInstance(currencyCode) }.getOrNull()
    val formatter = if (currency == null) NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    } else NumberFormat.getCurrencyInstance(regionLocale(countryCode)).apply {
        this.currency = currency
        minimumFractionDigits = currency.defaultFractionDigits.coerceAtLeast(0)
        maximumFractionDigits = minimumFractionDigits
    }
    return formatter.format(amount)
}

@Composable
internal fun RegionDropdown(label: String, selected: String, options: List<Pair<String, String>>, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val value = options.firstOrNull { it.first == selected }?.second
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CenteredHeading(label, MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth
            Button(onClick = { query = ""; expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(value ?: "Select ${label.lowercase(Locale.ROOT)}", Modifier.weight(1f))
                Text("⌄")
            }
            DropdownMenu(expanded, { expanded = false }, Modifier.width(width).heightIn(max = 360.dp)) {
                Box(Modifier.padding(horizontal = 12.dp)) { Field("Search $label", query) { query = it } }
                val matches = options.filter { (code, name) ->
                    code.contains(query.trim(), ignoreCase = true) || name.contains(query.trim(), ignoreCase = true)
                }
                if (matches.isEmpty()) Text("No matches", Modifier.padding(16.dp))
                matches.forEach { (code, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { select(code); expanded = false })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanDateField(label: String, value: String, clearable: Boolean = false, select: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    CenteredHeading(label, MaterialTheme.typography.titleMedium)
    Secondary(if (value.isEmpty()) "Choose date" else dateLabel(value)) { open = true }
    if (clearable && value.isNotEmpty()) PlainAction("Clear date") { select("") }
    if (open) {
        val utcFormat = remember {
            SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = value.takeIf { it.isNotEmpty() }?.let { utcFormat.parse(it)?.time }
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                Button(enabled = state.selectedDateMillis != null, onClick = {
                    state.selectedDateMillis?.let { select(utcFormat.format(Date(it))) }
                    open = false
                }) { Text("Set date") }
            },
            dismissButton = { Button(onClick = { open = false }) { Text("Cancel") } }
        ) { DatePicker(state, showModeToggle = !clearable) }
    }
}
