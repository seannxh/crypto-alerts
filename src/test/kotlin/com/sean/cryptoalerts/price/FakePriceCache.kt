package com.sean.cryptoalerts.price

import java.math.BigDecimal

/** A PriceCache kept in a plain map, for tests that don't need a real Redis. */
class FakePriceCache : PriceCache {

    private val prices = mutableMapOf<String, BigDecimal>()

    override fun get(coins: Set<String>): Map<String, BigDecimal> = prices.filterKeys { it in coins }

    override fun put(prices: Map<String, BigDecimal>) {
        this.prices.putAll(prices)
    }
}
