package com.sean.cryptoalerts.alert

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlertEvaluationTest {

    private val user = "user-1"

    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val notified = mutableListOf<AlertRule>()
    private val service = AlertService(
        repository = InMemoryAlertRepository(),
        notifier = AlertNotifier { notified.add(it) },
        clock = Clock.fixed(now, ZoneOffset.UTC),
        meters = SimpleMeterRegistry(),
    )

    private fun prices(coin: String, price: String) = mapOf(coin to BigDecimal(price))

    @Test
    fun `an ABOVE rule fires when the price reaches the target`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        val fired = service.evaluate(prices("bitcoin", "100000"))

        assertEquals(1, fired.size)
        assertEquals(AlertStatus.TRIGGERED, fired[0].status)
        assertEquals(now, fired[0].triggeredAt)
        assertEquals(BigDecimal("100000"), fired[0].triggeredPrice)
    }

    @Test
    fun `a BELOW rule fires when the price drops to the target`() {
        service.create(user, "ethereum", Direction.BELOW, BigDecimal("2000"))

        val fired = service.evaluate(prices("ethereum", "1999.50"))

        assertEquals(1, fired.size)
    }

    @Test
    fun `a rule does not fire while the price has not crossed the target`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        service.create(user, "ethereum", Direction.BELOW, BigDecimal("2000"))

        assertTrue(service.evaluate(prices("bitcoin", "99999.99")).isEmpty())
        assertTrue(service.evaluate(prices("ethereum", "2000.01")).isEmpty())
        assertTrue(notified.isEmpty())
    }

    @Test
    fun `a rule fires only once`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        service.evaluate(prices("bitcoin", "101000"))
        val second = service.evaluate(prices("bitcoin", "102000"))

        assertTrue(second.isEmpty())
        assertEquals(1, notified.size)
    }

    @Test
    fun `a rule is ignored when there is no price for its coin`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("1"))

        assertTrue(service.evaluate(prices("ethereum", "5000")).isEmpty())
    }

    @Test
    fun `the user is notified with the triggered rule`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        service.evaluate(prices("bitcoin", "100500"))

        assertEquals(BigDecimal("100500"), notified.single().triggeredPrice)
    }

    @Test
    fun `a failing notifier does not stop the rule from being marked as fired`() {
        val failing = AlertService(
            repository = InMemoryAlertRepository(),
            notifier = AlertNotifier { error("email provider is down") },
            clock = Clock.fixed(now, ZoneOffset.UTC),
            meters = SimpleMeterRegistry(),
        )
        failing.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        val fired = failing.evaluate(prices("bitcoin", "100500"))

        assertEquals(1, fired.size)
        assertEquals(AlertStatus.TRIGGERED, failing.list(user).single().status)
    }

    @Test
    fun `activeCoins lists only coins with active rules`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        service.create(user, "ethereum", Direction.BELOW, BigDecimal("2000"))
        service.evaluate(prices("bitcoin", "100500"))

        assertEquals(setOf("ethereum"), service.activeCoins())
    }

    @Test
    fun `markTriggered returns null for an unknown rule`() {
        assertNull(InMemoryAlertRepository().markTriggered("nope", BigDecimal.ONE, now))
    }
}
