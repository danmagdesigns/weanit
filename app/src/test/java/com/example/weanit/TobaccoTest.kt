package com.example.weanit

import org.junit.Assert.assertEquals
import org.junit.Test

class TobaccoTest {
    @Test
    fun rollupCostsAndStockUseTheEnteredYieldAndPackAmounts() {
        val setup = TobaccoSetup(
            TobaccoKind.ROLLUPS,
            TobaccoPack("Tobacco", 30.0, 15.0),
            rollupsPerPouch = 60,
            papers = TobaccoPack("Papers", 50.0, 0.50),
            filters = TobaccoPack("Filters", 120.0, 1.40)
        )

        assertEquals(0.5, setup.amountPerUse, 0.0001)
        assertEquals(15.0 / 60 + 0.50 / 50 + 1.40 / 120, setup.costPerUse, 0.0001)
        assertEquals(28.5, setup.product.remaining(3 * setup.amountPerUse), 0.0001)
        assertEquals(47.0, requireNotNull(setup.papers).remaining(3.0), 0.0001)
        assertEquals(117.0, requireNotNull(setup.filters).remaining(3.0), 0.0001)
    }

    @Test
    fun restockStartsFromTheEnteredQuantityEvenAfterPreviousStockRanOut() {
        val pack = TobaccoPack("Cigars", 5.0, 10.0)
        assertEquals(0.0, pack.remaining(7.0), 0.0001)
        val adjusted = pack.withRemaining(5.0, 7.0)
        assertEquals(4.0, adjusted.remaining(8.0), 0.0001)
        assertEquals(2.0, TobaccoSetup(TobaccoKind.CIGARS, adjusted).costPerUse, 0.0001)
    }
}
