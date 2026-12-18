package com.sean.cryptoalerts.coin

import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CoinCatalogTest {

    private class MutableClock(var now: Instant = Instant.parse("2026-01-01T00:00:00Z")) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
        override fun instant(): Instant = now
    }

    private class FakeSource : CoinSource {
        var coins = listOf(Coin("bitcoin", "BTC", "Bitcoin"))
        var failing = false
        var calls = 0
        var lastLimit = 0

        override fun fetchTop(limit: Int): List<Coin> {
            calls++
            lastLimit = limit
            check(!failing) { "CoinGecko is down" }
            return coins
        }
    }

    private val clock = MutableClock()
    private val source = FakeSource()
    private val catalog = CoinCatalog(source, clock, count = 250, ttlMinutes = 60)

    @Test
    fun `loads the list the first time and asks for the configured number of coins`() {
        assertEquals(source.coins, catalog.list())
        assertEquals(250, source.lastLimit)
    }

    @Test
    fun `keeps the list for the whole hour without asking again`() {
        catalog.list()
        clock.now = clock.now.plus(Duration.ofMinutes(59))

        catalog.list()

        assertEquals(1, source.calls)
    }

    @Test
    fun `refreshes the list once the hour is over`() {
        catalog.list()
        source.coins = listOf(Coin("ethereum", "ETH", "Ethereum"))
        clock.now = clock.now.plus(Duration.ofMinutes(61))

        assertEquals(source.coins, catalog.list())
        assertEquals(2, source.calls)
    }

    @Test
    fun `keeps serving the old list when a refresh fails`() {
        val old = catalog.list()
        source.failing = true
        clock.now = clock.now.plus(Duration.ofMinutes(61))

        assertEquals(old, catalog.list())
    }

    @Test
    fun `fails when there is no list at all yet`() {
        source.failing = true

        assertFailsWith<IllegalStateException> { catalog.list() }
    }

    @Test
    fun `an empty answer is not kept as the list`() {
        source.coins = emptyList()

        assertFailsWith<IllegalStateException> { catalog.list() }

        source.coins = listOf(Coin("bitcoin", "BTC", "Bitcoin"))
        assertEquals(source.coins, catalog.list())
    }
}
