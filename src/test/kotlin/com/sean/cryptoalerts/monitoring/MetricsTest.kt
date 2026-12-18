package com.sean.cryptoalerts.monitoring

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.AlertService
import com.sean.cryptoalerts.alert.Direction
import com.sean.cryptoalerts.alert.InMemoryAlertRepository
import com.sean.cryptoalerts.auth.AuthService
import com.sean.cryptoalerts.auth.InMemoryUserRepository
import com.sean.cryptoalerts.price.CachingPriceSource
import com.sean.cryptoalerts.price.FakePriceCache
import com.sean.cryptoalerts.price.PriceSource
import com.sean.cryptoalerts.price.PriceWatcher
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Checks that each business metric moves when it should, using a registry that lives in memory. */
class MetricsTest {

    private val meters = SimpleMeterRegistry()
    private val user = "user-1"

    private val alerts = AlertService(InMemoryAlertRepository(), AlertNotifier { }, Clock.systemUTC(), meters)

    private fun counter(name: String, vararg tags: String) = meters.get(name).tags(*tags).counter().count()
    private fun activeAlerts() = meters.get("alerts.active").gauge().value()

    // --- alerts ---

    @Test
    fun `creating an alert counts it by direction`() {
        alerts.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        alerts.create(user, "ethereum", Direction.ABOVE, BigDecimal("5000"))
        alerts.create(user, "bitcoin", Direction.BELOW, BigDecimal("50000"))

        assertEquals(2.0, counter("alerts.added", "direction", "ABOVE"))
        assertEquals(1.0, counter("alerts.added", "direction", "BELOW"))
    }

    @Test
    fun `an alert that is refused is not counted as created`() {
        repeat(AlertService.MAX_ACTIVE_ALERTS_PER_USER) { alerts.create(user, "coin-$it", Direction.ABOVE, BigDecimal.ONE) }

        assertFailsWith<ResponseStatusException> { alerts.create(user, "one-too-many", Direction.ABOVE, BigDecimal.ONE) }

        assertEquals(AlertService.MAX_ACTIVE_ALERTS_PER_USER.toDouble(), counter("alerts.added", "direction", "ABOVE"))
    }

    @Test
    fun `an alert that fires is counted once, however often it is evaluated`() {
        alerts.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        alerts.create(user, "ethereum", Direction.BELOW, BigDecimal("2000"))
        assertEquals(0.0, counter("alerts.fired", "direction", "ABOVE"))

        alerts.evaluate(mapOf("bitcoin" to BigDecimal("100500"), "ethereum" to BigDecimal("3000")))
        alerts.evaluate(mapOf("bitcoin" to BigDecimal("100500"), "ethereum" to BigDecimal("3000")))

        assertEquals(1.0, counter("alerts.fired", "direction", "ABOVE"))
        assertEquals(0.0, counter("alerts.fired", "direction", "BELOW"))
    }

    @Test
    fun `the gauge reports the number of active alerts`() {
        assertEquals(0.0, activeAlerts())

        alerts.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        alerts.create("user-2", "ethereum", Direction.BELOW, BigDecimal("2000"))
        assertEquals(2.0, activeAlerts())

        // A fired alert is no longer active, and neither is a deleted one.
        alerts.evaluate(mapOf("bitcoin" to BigDecimal("100500")))
        assertEquals(1.0, activeAlerts())
        alerts.delete("user-2", alerts.list("user-2").single().id)
        assertEquals(0.0, activeAlerts())
    }

    // --- price cache ---

    private val cache = FakePriceCache()
    private val cachingSource = CachingPriceSource(
        { coins -> coins.associateWith { BigDecimal("100") } }, cache, meters,
    )

    @Test
    fun `the cache counts coins it already had as hits and coins it had to fetch as misses`() {
        cachingSource.fetchPrices(setOf("bitcoin", "ethereum"))
        assertEquals(0.0, counter("price.cache.hits"))
        assertEquals(2.0, counter("price.cache.misses"))

        cachingSource.fetchPrices(setOf("bitcoin", "ethereum", "solana"))

        assertEquals(2.0, counter("price.cache.hits"))
        assertEquals(3.0, counter("price.cache.misses"))
    }

    // --- price watcher ---

    private fun watcherWith(source: PriceSource) = PriceWatcher(alerts, source, meters)
    private fun fetchCount() = meters.get("price.fetch").timer().count()

    @Test
    fun `a price fetch is timed`() {
        alerts.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        watcherWith { coins -> coins.associateWith { BigDecimal("90000") } }.poll()

        assertEquals(1L, fetchCount())
        assertEquals(0.0, counter("price.fetch.failures"))
    }

    @Test
    fun `a failed price fetch is timed and counted as a failure`() {
        alerts.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        val watcher = watcherWith { error("CoinGecko is down") }

        watcher.poll()
        watcher.poll()

        assertEquals(2L, fetchCount())
        assertEquals(2.0, counter("price.fetch.failures"))
    }

    @Test
    fun `nothing is timed when there is nothing to watch`() {
        watcherWith { error("must not be called") }.poll()

        assertEquals(0L, fetchCount())
        assertEquals(0.0, counter("price.fetch.failures"))
    }

    // --- logins ---

    private val auth = AuthService(InMemoryUserRepository(), BCryptPasswordEncoder(), Clock.systemUTC(), meters)

    @Test
    fun `logins are counted by result`() {
        auth.register("sean@example.com", "correct-horse-battery")
        assertEquals(0.0, counter("logins", "result", "success"))

        auth.login("sean@example.com", "correct-horse-battery")
        assertFailsWith<ResponseStatusException> { auth.login("sean@example.com", "wrong-password") }
        assertFailsWith<ResponseStatusException> { auth.login("nobody@example.com", "wrong-password") }
        assertFailsWith<ResponseStatusException> { auth.login("sean@example.com", "x".repeat(100)) }

        assertEquals(1.0, counter("logins", "result", "success"))
        assertEquals(3.0, counter("logins", "result", "failure"))
    }

    // --- the cardinality rule ---

    @Test
    fun `no meter has a tag that a user could fill with their own values`() {
        alerts.create(user, "a-coin-someone-made-up", Direction.ABOVE, BigDecimal.ONE)
        alerts.evaluate(mapOf("a-coin-someone-made-up" to BigDecimal("2")))
        cachingSource.fetchPrices(setOf("a-coin-someone-made-up"))
        auth.register("sean@example.com", "correct-horse-battery")
        auth.login("sean@example.com", "correct-horse-battery")

        val allowed = mapOf("direction" to setOf("ABOVE", "BELOW"), "result" to setOf("success", "failure"))
        for (tag in meters.meters.flatMap { it.id.tags }) {
            assertTrue(tag.value in (allowed[tag.key] ?: emptySet()), "unexpected tag ${tag.key}=${tag.value}")
        }
    }
}
