package com.example.weanit

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import java.io.Serializable

internal const val VAPE_STOCK_NOTE =
    "Vape stock is an estimate. How quickly you go through liquid depends on your device and how you vape. Update your spares when you open one or restock. Liquid estimates can vary as the app learns your usage."

internal data class VapeDraft(
    val supply: VapeSupply = VapeSupply.USAGE,
    val device: String = "",
    val name: String = "",
    val flavour: String = "",
    val mg: String = "",
    val ml: String = "",
    val duration: String = "",
    val puffs: String = "",
    val track: Boolean = false,
    val spares: String = "",
    val inUse: Boolean = false,
    val pack: String = "",
    val price: String = ""
) : Serializable {
    fun product(today: String): VapeProduct? {
        if (listOf(mg, ml, duration, price).any { it.isNotBlank() && it.amount() == null }) return null
        if (ml.isNotBlank() && ml.amount() == 0.0 || duration.isNotBlank() && duration.amount() == 0.0) return null
        val count = spares.toIntOrNull()?.takeIf { it >= 0 }
        val packCount = pack.toIntOrNull()?.takeIf { it > 0 }
        if (track && count == null || pack.isNotBlank() && packCount == null) return null
        return VapeProduct(name.trim(), flavour.trim(), mg.amount(), ml.amount(), duration.amount(),
            count.takeIf { track }, today.takeIf { track && inUse }, packCount = packCount, packPrice = price.amount(),
            openingDateKnown = !(track && inUse))
    }
}

@Composable
internal fun VapeOnboardingFields(draft: VapeDraft, change: (VapeDraft) -> Unit) {
    CenteredHeading("Your vaping setup", MaterialTheme.typography.titleMedium)
    VapeSupply.entries.forEach { supply ->
        Choice(supply.label, supply == draft.supply) { change(draft.copy(supply = supply, track = false)) }
    }
    VapeProductFields(draft, change)
    Field("Typical puffs per session (optional)", draft.puffs) { change(draft.copy(puffs = it)) }
}

@Composable
internal fun VapeProductFields(draft: VapeDraft, change: (VapeDraft) -> Unit) {
    val nameLabel = when (draft.supply) {
        VapeSupply.POD -> "Pod or cartridge name (optional)"
        VapeSupply.LIQUID -> "E-liquid name (optional)"
        VapeSupply.DISPOSABLE, VapeSupply.USAGE -> "Vape name (optional)"
    }
    Field(nameLabel, draft.name) { change(draft.copy(name = it)) }
    Field("Flavour (optional)", draft.flavour) { change(draft.copy(flavour = it)) }
    Field("Nicotine strength (mg/mL)", draft.mg) { change(draft.copy(mg = it)) }
    Body("Use the value on the label. Enter 0 for nicotine-free or leave blank if unsure.")
    if (draft.supply != VapeSupply.USAGE) {
        val item = draft.supply.item
        Field("Liquid per $item (mL, optional)", draft.ml) { change(draft.copy(ml = it)) }
        Field("How many days does one $item last? (optional)", draft.duration) { change(draft.copy(duration = it)) }
        Choice("Track stock", draft.track) { change(draft.copy(track = !draft.track)) }
        if (draft.track) {
            Body(VAPE_STOCK_NOTE)
            Field("Unopened spares", draft.spares) { change(draft.copy(spares = it)) }
            Choice("One $item already in use", draft.inUse) { change(draft.copy(inUse = !draft.inUse)) }
        }
    }
}
