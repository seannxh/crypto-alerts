package com.sean.cryptoalerts.price

import java.math.BigDecimal

/**
 * Where current prices come from.
 *
 * It is an interface so tests can use a fake and another provider can be
 * swapped in later.
 */
fun interface PriceSource {
    /** Returns the current USD price for each coin it knows. Unknown coins are left out. */
    fun fetchPrices(coins: Set<String>): Map<String, BigDecimal>
}
