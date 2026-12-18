package com.sean.cryptoalerts.price

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CachingPriceSourceTest {

    private val cache = FakePriceCache()
    private val requested = mutableListOf<Set<String>>()

    private val realSource = PriceSource { coins ->
        requested.add(coins)
        coins.filter { it != "notacoin" }.associateWith { BigDecimal("100") }
    }

    private val source = CachingPriceSource(realSource, cache, SimpleMeterRegistry())

    @Test
    fun `a cold cache asks the real source and saves the answer`() {
        val prices = source.fetchPrices(setOf("bitcoin", "ethereum"))

        assertEquals(setOf("bitcoin", "ethereum"), prices.keys)
        assertEquals(listOf(setOf("bitcoin", "ethereum")), requested)
        assertEquals(setOf("bitcoin", "ethereum"), cache.get(setOf("bitcoin", "ethereum")).keys)
    }

    @Test
    fun `cached coins are not requested again`() {
        source.fetchPrices(setOf("bitcoin"))
        requested.clear()

        val prices = source.fetchPrices(setOf("bitcoin"))

        assertEquals(BigDecimal("100"), prices["bitcoin"])
        assertTrue(requested.isEmpty())
    }

    @Test
    fun `only the missing coins are requested`() {
        cache.put(mapOf("bitcoin" to BigDecimal("90000")))

        val prices = source.fetchPrices(setOf("bitcoin", "ethereum"))

        assertEquals(listOf(setOf("ethereum")), requested)
        assertEquals(BigDecimal("90000"), prices["bitcoin"])
        assertEquals(BigDecimal("100"), prices["ethereum"])
    }

    @Test
    fun `a coin the real source does not know is left out`() {
        val prices = source.fetchPrices(setOf("bitcoin", "notacoin"))

        assertEquals(setOf("bitcoin"), prices.keys)
    }
}
