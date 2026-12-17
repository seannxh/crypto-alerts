package com.sean.cryptoalerts.price

import java.math.BigDecimal

/**
 * A short-lived memory of recent prices, shared by every copy of the app.
 * Prices expire on their own, so nothing here is ever very old.
 */
interface PriceCache {
    /** Returns the cached price of each coin. Coins that are missing or expired are left out. */
    fun get(coins: Set<String>): Map<String, BigDecimal>

    fun put(prices: Map<String, BigDecimal>)
}
