package com.example.weanit

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

private enum class StockAction { ADD, RESTOCK, EDIT, FINISH, HISTORY }

@Composable
internal fun VapeStockPanel(setup: VapeSetup, today: String, profile: Profile, history: Map<String, Day>, save: (VapeSetup) -> Unit) {
    val product = setup.product
    var action by rememberSaveable { mutableStateOf<StockAction?>(null) }
    val finishedDevices = setup.products.flatMap { saved ->
        saved.cycles.filter { it.finishedMinute != null }.map { cycle -> saved.label to cycle }
    }.sortedWith(compareByDescending<Pair<String, VapeCycle>> { it.second.finished }.thenByDescending { it.second.finishedMinute })
    Panel {
        CenteredHeading(if (setup.supply == VapeSupply.USAGE) "Vape products" else "Vape products and stock", MaterialTheme.typography.titleMedium)
        if (setup.device.isNotBlank()) Body(setup.device)
        setup.products.forEachIndexed { index, saved ->
            Choice(saved.label, index == setup.selected) { save(setup.copy(selected = index)) }
        }
        Secondary(if (setup.supply == VapeSupply.DISPOSABLE) "Add a new device" else "Add a product") { action = StockAction.ADD }
        if (setup.supply == VapeSupply.DISPOSABLE || finishedDevices.isNotEmpty()) {
            Secondary("View device history") { action = StockAction.HISTORY }
        }
        if (product != null) Secondary("Edit selected product") { action = StockAction.EDIT }
        if (setup.supply == VapeSupply.DISPOSABLE && product != null) {
            val finished = product.cycles.lastOrNull()
            finished?.let {
                Body("Last device finished · ${dateLabel(it.finished)}")
                Body(it.sessions?.let { count -> "$count sessions logged for this device" } ?: "Session total unavailable")
                Body(it.puffs?.let { count -> "$count puffs logged for this device" } ?: "Puff total unavailable")
            }
            if (product.opened != null || finished == null) Primary("Finish this device") {
                action = StockAction.FINISH
            } else Primary("Start another of this device") {
                save(setup.withProduct(product.copy(opened = today, openedMinute = minuteNow(), openingDateKnown = true,
                    spares = product.spares?.let { (it - 1).coerceAtLeast(0) })))
            }
            if (product.spares != null) {
                Body(VAPE_STOCK_NOTE)
                Body("${product.spares} unopened")
                Secondary("Restocked") { action = StockAction.RESTOCK }
            }
        } else if (setup.supply != VapeSupply.USAGE && product?.spares != null) {
            val item = setup.supply.item
            Body(VAPE_STOCK_NOTE)
            Body("${product.spares} unopened · ${if (product.opened != null) "1 in use" else "none in use"}")
            product.cycles.lastOrNull()?.let { cycle ->
                val days = planDaysBetween(cycle.opened, cycle.finished)
                Body(if (days == 0) "Your last $item was finished the same day." else "Your last $item lasted $days days.")
            } ?: product.usualDays?.let { Body("Your estimate · ${it.strengthInput()} days per $item") }
            if (product.opened != null) Primary("Finished this $item") {
                save(setup.withProduct(product.copy(
                    opened = null,
                    cycles = product.cycles + listOfNotNull(VapeCycle(product.opened, today).takeIf { product.openingDateKnown })
                )))
            } else if (product.spares > 0) Primary("Opened a $item") {
                save(setup.withProduct(product.copy(spares = product.spares - 1, opened = today, openingDateKnown = true)))
            }
            Secondary("Restocked") { action = StockAction.RESTOCK }
        }
    }

    val activeAction = action ?: return
    val close = { action = null }
    if (activeAction == StockAction.HISTORY) {
        DialogContent("Device history", close) {
            if (setup.supply == VapeSupply.DISPOSABLE) {
                setup.products.filter { it.opened != null }.forEach { device ->
                    CenteredHeading(device.label, MaterialTheme.typography.titleMedium)
                    Body("In use")
                    if (device.openingDateKnown) device.opened?.let { Body("Started ${dateLabel(it)}") }
                    androidx.compose.material3.HorizontalDivider()
                }
            }
            if (finishedDevices.isEmpty()) Body("Finished devices will appear here.")
            finishedDevices.forEach { (label, cycle) ->
                CenteredHeading(cycle.productLabel ?: label, MaterialTheme.typography.titleMedium)
                Body("Finished ${dateLabel(cycle.finished)}")
                if (cycle.openingKnown) {
                    val days = planDaysBetween(cycle.opened, cycle.finished)
                    Body("Started ${dateLabel(cycle.opened)} · ${if (days == 0) "same-day use" else "$days days"}")
                }
                Body(cycle.sessions?.let { "$it sessions" } ?: "Session total unavailable")
                Body(cycle.puffs?.let { "About $it puffs" } ?: "Puff total unavailable")
                androidx.compose.material3.HorizontalDivider()
            }
        }
        return
    }
    if (activeAction == StockAction.FINISH && product != null) {
        val preview = product.finishDisposable(history, profile.trackingSince, today, minuteNow(), setup.selected)
        val cycle = preview.cycles.last()
        var sessions by rememberSaveable { mutableStateOf(cycle.sessions?.toString().orEmpty()) }
        var puffs by rememberSaveable { mutableStateOf(cycle.puffs?.toString().orEmpty()) }
        var error by rememberSaveable { mutableStateOf(false) }
        DialogContent("Finish this device", close) {
            Body(product.label)
            Body("Totals are based on entries linked to this device. If you used whole-day logging or a device counter, you can enter an estimate here.")
            Field("Sessions (optional)", sessions) { sessions = it }
            Field("Approximate puffs (optional)", puffs) { puffs = it }
            if (error) Body("Enter non-negative whole numbers or leave the totals blank.")
            Primary("Save finished device") {
                val sessionCount = sessions.trim().toIntOrNull()?.takeIf { it >= 0 }
                val puffCount = puffs.trim().toLongOrNull()?.takeIf { it >= 0 }
                error = (sessions.isNotBlank() && sessionCount == null) || (puffs.isNotBlank() && puffCount == null)
                if (!error) {
                    val completed = preview.copy(cycles = preview.cycles.dropLast(1) +
                        cycle.copy(sessions = sessionCount, puffs = puffCount))
                    save(setup.withProduct(completed))
                    close()
                }
            }
        }
        return
    }
    val symbol = currencySymbol(profile.countryCode, profile.currencyCode)
    if (activeAction == StockAction.RESTOCK && product != null) {
        var quantity by rememberSaveable { mutableStateOf(product.packCount?.toString().orEmpty()) }
        var price by rememberSaveable { mutableStateOf(product.packPrice?.strengthInput().orEmpty()) }
        var error by rememberSaveable { mutableStateOf(false) }
        DialogContent("Restock", close) {
            Field("Number added", quantity) { quantity = it }
            Field("Total paid (optional)", price, symbol) { price = it }
            if (error) Body("Enter a positive quantity and a valid price, or leave price blank.")
            Primary("Save restock") {
                val added = quantity.toIntOrNull()?.takeIf { it in 1..1000000 }
                val paid = price.amount()
                error = added == null || (price.isNotBlank() && paid == null)
                if (!error && added != null) {
                    val updated = setup.withProduct(product.copy(spares = (product.spares ?: 0) + added))
                    save(updated.copy(purchases = updated.purchases + listOfNotNull(paid?.let { VapePurchase(today, it) })))
                    close()
                }
            }
        }
    } else {
        val existing = product.takeIf { activeAction == StockAction.EDIT }
        var draft by rememberSaveable {
            mutableStateOf(VapeDraft(
                supply = setup.supply, name = existing?.name.orEmpty(), flavour = existing?.flavour.orEmpty(),
                mg = existing?.mg?.strengthInput().orEmpty(), ml = existing?.ml?.strengthInput().orEmpty(),
                duration = existing?.usualDays?.strengthInput().orEmpty(), track = existing?.spares != null,
                spares = existing?.spares?.toString().orEmpty(), inUse = existing?.opened != null,
                pack = existing?.packCount?.toString().orEmpty(), price = existing?.packPrice?.strengthInput().orEmpty()
            ))
        }
        var error by rememberSaveable { mutableStateOf(false) }
        DialogContent(if (existing == null) "Add a vape product" else "Edit vape product", close) {
            if (existing != null && setup.products.size == 1) VapeSupply.entries.forEach { supply ->
                Choice(supply.label, draft.supply == supply) { draft = draft.copy(supply = supply, track = false) }
            }
            VapeProductFields(draft) { draft = it }
            if (draft.track) {
                Field("Items per pack (optional)", draft.pack) { draft = draft.copy(pack = it) }
                Field("Price per pack (optional)", draft.price, symbol) { draft = draft.copy(price = it) }
            }
            if (error) Body("Check the product amounts before saving.")
            Primary("Save product") {
                val entered = draft.product(today)
                error = entered == null
                if (entered != null) {
                    val updated = if (existing == null) setup.copy(
                        products = setup.products + if (setup.supply == VapeSupply.DISPOSABLE)
                            entered.copy(opened = today, openedMinute = minuteNow(), openingDateKnown = true)
                            else entered,
                        selected = setup.products.size
                    ) else setup.withProduct(entered.copy(
                        opened = if (draft.supply == VapeSupply.DISPOSABLE) existing.opened
                            else if (entered.opened != null) existing.opened ?: entered.opened else null,
                        openedMinute = existing.openedMinute,
                        cycles = existing.cycles,
                        openingDateKnown = if (existing.opened != null && entered.opened != null) existing.openingDateKnown
                            else entered.openingDateKnown
                    )).copy(supply = draft.supply)
                    save(updated)
                    close()
                }
            }
        }
    }
}

@Composable
internal fun VapeGoalsPanel(setup: VapeSetup, save: (VapeSetup) -> Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    Panel {
        CenteredHeading("Personal vaping goals", MaterialTheme.typography.titleMedium)
        setup.minimumGap?.let { Body("Minimum gap · $it minutes between sessions") }
        setup.freeFrom?.let { start -> setup.freeTo?.let { end ->
            Body("Vape-free window · ${timeLabel(start, LocalClockFormat.current)}–${timeLabel(end, LocalClockFormat.current)}")
        } }
        Secondary("Edit gap and vape-free window") { edit = true }
    }
    if (edit) {
        var gap by rememberSaveable { mutableStateOf(setup.minimumGap?.toString().orEmpty()) }
        var enabled by rememberSaveable { mutableStateOf(setup.freeFrom != null) }
        var from by rememberSaveable { mutableStateOf(timeLabel(setup.freeFrom ?: 720)) }
        var to by rememberSaveable { mutableStateOf(timeLabel(setup.freeTo ?: 780)) }
        var error by rememberSaveable { mutableStateOf(false) }
        DialogContent("Personal vaping goals", { edit = false }) {
            Field("Minimum gap in minutes (optional)", gap) { gap = it }
            Choice("Set a vape-free window", enabled) { enabled = !enabled }
            if (enabled) {
                TimeFields("Window start", from) { from = it }
                TimeFields("Window end", to) { to = it }
            }
            if (error) Text("Enter a valid gap and two different times.", color = MaterialTheme.colorScheme.error)
            DialogSave("Save goals") {
                val minutes = gap.toIntOrNull()?.takeIf { it in 1..1440 }
                val start = if (enabled) parseTimeField(from) else null
                val end = if (enabled) parseTimeField(to) else null
                error = (gap.isNotBlank() && minutes == null) || (enabled && (start == null || end == null || start == end))
                if (!error) {
                    save(setup.copy(minimumGap = minutes, freeFrom = start, freeTo = end))
                    edit = false
                }
            }
        }
    }
}
