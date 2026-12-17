package com.sean.cryptoalerts.price

import org.springframework.stereotype.Component
import java.math.BigDecimal

/** Remembers the most recent price of each coin, so other code can read it without calling the API. */
@Component
class PriceCache {

    // Replaced as a whole, never edited in place, so readers always see a complete map.
    @Volatile
    private var prices: Map<String, BigDecimal> = emptyMap()

    @Synchronized
    fun update(latest: Map<String, BigDecimal>) {
        prices = prices + latest
    }

    fun all(): Map<String, BigDecimal> = prices
}
