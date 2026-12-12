package com.example.weanit

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.text.NumberFormat

internal class TobaccoForm {
    var kind by mutableStateOf(TobaccoKind.CIGARETTES)
    var product by mutableStateOf("")
    var amount by mutableStateOf("")
    var price by mutableStateOf("")
    var rollupCount by mutableStateOf("")
    var includeSupplies by mutableStateOf(false)
    var paper by mutableStateOf("")
    var paperCount by mutableStateOf("")
    var paperPrice by mutableStateOf("")
    var filter by mutableStateOf("")
    var filterCount by mutableStateOf("")
    var filterPrice by mutableStateOf("")

    fun setup(): TobaccoSetup? {
        val rolls = kind == TobaccoKind.ROLLUPS
        val pack = pack(product, amount, price, whole = !rolls) ?: return null
        val count = if (rolls) rollupCount.trim().toIntOrNull()?.takeIf { it in 1..99999 } ?: return null else null
        if (!rolls || !includeSupplies) return TobaccoSetup(kind, pack, count)
        val papers = pack(paper, paperCount, paperPrice) ?: return null
        val filters = pack(filter, filterCount, filterPrice) ?: return null
        return TobaccoSetup(kind, pack, count, papers, filters)
    }

    private fun pack(name: String, quantity: String, price: String, whole: Boolean = true): TobaccoPack? {
        val count = stockAmount(quantity, whole)?.takeIf { it > 0 } ?: return null
        val cost = price.amount() ?: return null
        if (name.isBlank()) return null
        return TobaccoPack(name.trim(), count, cost)
    }

    fun values() = arrayListOf(kind.name, product, amount, price, rollupCount, includeSupplies.toString(),
        paper, paperCount, paperPrice, filter, filterCount, filterPrice)

    companion object {
        fun restore(values: List<String>) = TobaccoForm().apply {
            kind = TobaccoKind.valueOf(values[0])
            product = values[1]
            amount = values[2]
            price = values[3]
            rollupCount = values[4]
            includeSupplies = values[5].toBoolean()
            paper = values[6]
            paperCount = values[7]
            paperPrice = values[8]
            filter = values[9]
            filterCount = values[10]
            filterPrice = values[11]
        }
    }
}

@Composable
internal fun rememberTobaccoForm(): TobaccoForm = rememberSaveable(
    saver = androidx.compose.runtime.saveable.listSaver(save = { it.values() }, restore = TobaccoForm::restore)
) { TobaccoForm() }

@Composable
internal fun TobaccoKindFields(form: TobaccoForm) {
    CenteredHeading("Tobacco type", MaterialTheme.typography.titleMedium)
    TobaccoKind.entries.forEach { kind ->
        Choice(kind.label, form.kind == kind) {
            if (form.kind != kind) {
                form.kind = kind
                form.product = ""
                form.amount = ""
                form.price = ""
            }
        }
    }
}

@Composable
internal fun TobaccoPackFields(form: TobaccoForm, symbol: String) {
    val rolls = form.kind == TobaccoKind.ROLLUPS
    Field(if (rolls) "Rolling tobacco name" else "Product name", form.product) { form.product = it }
    Field(if (rolls) "Tobacco per pouch (g)" else "${form.kind.label} per pack", form.amount) { form.amount = it }
    Field(if (rolls) "Price per pouch" else "Price per pack", form.price, symbol) { form.price = it }
    Body("Stock starts with one pack or pouch. You can adjust the amount left on Today.")
    if (!rolls) return

    Field("Estimated rollups per pouch", form.rollupCount) { form.rollupCount = it }
    Body("Example estimates: 30 g might make 30–60 rollups and 50 g might make 60–100. Enter what you usually get.")
    CenteredHeading("Include papers and filters in savings?", MaterialTheme.typography.titleMedium)
    Choice("Yes", form.includeSupplies) { form.includeSupplies = true }
    Choice("No", !form.includeSupplies) { form.includeSupplies = false }
    if (form.includeSupplies) {
        Field("Rolling paper name", form.paper) { form.paper = it }
        Field("Papers per pack", form.paperCount) { form.paperCount = it }
        Field("Paper pack price", form.paperPrice, symbol) { form.paperPrice = it }
        Field("Filter name", form.filter) { form.filter = it }
        Field("Filters per pack", form.filterCount) { form.filterCount = it }
        Field("Filter pack price", form.filterPrice, symbol) { form.filterPrice = it }
    }
}

private fun stockAmount(value: String, whole: Boolean): Double? =
    if (whole) value.trim().toIntOrNull()?.takeIf { it in 0..1_000_000 }?.toDouble() else value.amount()

private fun stockLabel(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)

@Composable
internal fun TobaccoStock(tracker: Tracker, edit: () -> Unit) {
    val profile = requireNotNull(tracker.profile)
    val setup = profile.tobacco
    val used = tracker.tobaccoUses
    Panel {
        CenteredHeading("Tobacco stock", MaterialTheme.typography.titleMedium)
        if (setup != null) {
            val estimated = if (setup.kind == TobaccoKind.ROLLUPS) "estimated " else ""
            Body("${setup.product.name} · $estimated${stockLabel(setup.product.remaining(used * setup.amountPerUse))} ${setup.stockUnit} left")
            setup.papers?.let { Body("${it.name} · ${stockLabel(it.remaining(used))} papers left") }
            setup.filters?.let { Body("${it.name} · ${stockLabel(it.remaining(used))} filters left") }
        }
        Secondary(if (setup == null) "Set up tobacco stock" else "Adjust stock") { edit() }
    }
}

@Composable
internal fun TobaccoStockDialog(tracker: Tracker, dismiss: () -> Unit, save: (TobaccoSetup) -> Unit) {
    val profile = requireNotNull(tracker.profile)
    val setup = profile.tobacco
    val used = tracker.tobaccoUses
    var error by rememberSaveable { mutableStateOf(false) }

    DialogContent(if (setup == null) "Set up tobacco stock" else "Adjust tobacco stock", dismiss) {
        if (setup == null) {
            val form = rememberTobaccoForm()
            TobaccoKindFields(form)
            TobaccoPackFields(form, currencySymbol(profile.countryCode, profile.currencyCode))
            Primary("Save tobacco stock") {
                val config = form.setup()
                error = config == null
                if (config != null) save(config.copy(
                    product = config.product.withRemaining(config.product.amount, used * config.amountPerUse),
                    papers = config.papers?.let { it.withRemaining(it.amount, used) },
                    filters = config.filters?.let { it.withRemaining(it.amount, used) }
                ))
            }
        } else {
            fun input(value: Double) = value.toBigDecimal().setScale(4, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString()
            var productStock by rememberSaveable { mutableStateOf(input(setup.product.remaining(used * setup.amountPerUse))) }
            var paperStock by rememberSaveable { mutableStateOf(setup.papers?.let { input(it.remaining(used)) }.orEmpty()) }
            var filterStock by rememberSaveable { mutableStateOf(setup.filters?.let { input(it.remaining(used)) }.orEmpty()) }
            Field("Remaining ${setup.stockUnit}", productStock) { productStock = it }
            setup.papers?.let { Field("Papers remaining", paperStock) { paperStock = it } }
            setup.filters?.let { Field("Filters remaining", filterStock) { filterStock = it } }
            Primary("Save tobacco stock") {
                val product = stockAmount(productStock, whole = setup.kind != TobaccoKind.ROLLUPS)
                val papers = stockAmount(paperStock, whole = true)
                val filters = stockAmount(filterStock, whole = true)
                error = product == null || (setup.papers != null && papers == null) ||
                    (setup.filters != null && filters == null)
                if (!error && product != null) save(setup.copy(
                    product = setup.product.withRemaining(product, used * setup.amountPerUse),
                    papers = setup.papers?.withRemaining(requireNotNull(papers), used),
                    filters = setup.filters?.withRemaining(requireNotNull(filters), used)
                ))
            }
        }
        if (error) Text("Check the names, amounts and prices, then try again.", color = MaterialTheme.colorScheme.error)
    }
}
