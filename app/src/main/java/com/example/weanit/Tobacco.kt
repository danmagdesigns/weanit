package com.example.weanit

internal enum class TobaccoKind(val label: String, val unit: String, val units: String) {
    CIGARETTES("Cigarettes", "cigarette", "cigarettes"),
    ROLLUPS("Rollups", "rollup", "rollups"),
    CIGARS("Cigars", "cigar", "cigars")
}

internal data class TobaccoPack(
    val name: String,
    val amount: Double,
    val price: Double,
    val available: Double = amount
) {
    fun remaining(used: Double): Double = (available - used).coerceAtLeast(0.0)
    fun withRemaining(left: Double, used: Double): TobaccoPack = copy(available = left + used)
}

internal data class TobaccoSetup(
    val kind: TobaccoKind,
    val product: TobaccoPack,
    val rollupsPerPouch: Int? = null,
    val papers: TobaccoPack? = null,
    val filters: TobaccoPack? = null
) {
    val amountPerUse: Double get() = rollupsPerPouch?.let { product.amount / it } ?: 1.0
    val costPerUse: Double get() = product.price / (rollupsPerPouch?.toDouble() ?: product.amount) +
        (papers?.let { it.price / it.amount } ?: 0.0) +
        (filters?.let { it.price / it.amount } ?: 0.0)
    val stockUnit: String get() = if (kind == TobaccoKind.ROLLUPS) "g" else kind.units
}
