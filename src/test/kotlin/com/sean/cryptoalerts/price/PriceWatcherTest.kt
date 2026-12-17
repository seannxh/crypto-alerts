package com.sean.cryptoalerts.price

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.AlertRule
import com.sean.cryptoalerts.alert.AlertService
import com.sean.cryptoalerts.alert.AlertStatus
import com.sean.cryptoalerts.alert.Direction
import com.sean.cryptoalerts.alert.InMemoryAlertRepository
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PriceWatcherTest {

    private val notified = mutableListOf<AlertRule>()
    private val fetchedCoins = mutableListOf<Set<String>>()
    private val cache = FakePriceCache()
    private val service = AlertService(InMemoryAlertRepository(), AlertNotifier { notified.add(it) }, Clock.systemUTC())

    private fun watcherWith(source: PriceSource) = PriceWatcher(service, source, cache)

    private fun fakePrices(vararg prices: Pair<String, String>) = PriceSource { coins ->
        fetchedCoins.add(coins)
        prices.associate { (coin, price) -> coin to BigDecimal(price) }
    }

    @Test
    fun `poll fires a rule when the price crosses its target`() {
        service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))

        watcherWith(fakePrices("bitcoin" to "100500")).poll()

        assertEquals(AlertStatus.TRIGGERED, service.list().single().status)
        assertEquals(1, notified.size)
    }

    @Test
    fun `poll only asks for coins that have active rules`() {
        service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))
        service.create("ethereum", Direction.BELOW, BigDecimal("2000"))

        watcherWith(fakePrices("bitcoin" to "90000", "ethereum" to "3000")).poll()

        assertEquals(listOf(setOf("bitcoin", "ethereum")), fetchedCoins)
    }

    @Test
    fun `poll does not call the API when there is nothing to watch`() {
        watcherWith(fakePrices()).poll()

        assertTrue(fetchedCoins.isEmpty())
    }

    @Test
    fun `poll remembers the latest prices`() {
        service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))

        watcherWith(fakePrices("bitcoin" to "90000")).poll()

        assertEquals(BigDecimal("90000"), cache.get(setOf("bitcoin"))["bitcoin"])
    }

    @Test
    fun `a coin with no price does not stop other alerts from firing`() {
        service.create("bitcoin", Direction.ABOVE, BigDecimal("1"))
        service.create("notacoin", Direction.ABOVE, BigDecimal("1"))

        watcherWith(fakePrices("bitcoin" to "100500")).poll()

        val byCoin = service.list().associateBy { it.coin }
        assertEquals(AlertStatus.TRIGGERED, byCoin.getValue("bitcoin").status)
        assertEquals(AlertStatus.ACTIVE, byCoin.getValue("notacoin").status)
    }

    @Test
    fun `poll survives a failing price source and leaves rules active`() {
        service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))
        val broken = PriceSource { error("CoinGecko is down") }

        watcherWith(broken).poll()

        assertEquals(AlertStatus.ACTIVE, service.list().single().status)
        assertTrue(notified.isEmpty())
    }
}
