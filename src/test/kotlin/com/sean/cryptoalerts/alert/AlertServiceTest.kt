package com.sean.cryptoalerts.alert

import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlertServiceTest {

    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val service = AlertService(
        repository = InMemoryAlertRepository(),
        notifier = AlertNotifier { },
        clock = Clock.fixed(now, ZoneOffset.UTC),
    )

    @Test
    fun `create stores an active rule with the current time`() {
        val rule = service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))

        assertEquals(AlertStatus.ACTIVE, rule.status)
        assertEquals(now, rule.createdAt)
        assertEquals(Direction.ABOVE, rule.direction)
        assertEquals(BigDecimal("100000"), rule.targetPrice)
    }

    @Test
    fun `create trims and lowercases the coin`() {
        val rule = service.create("  Ethereum ", Direction.BELOW, BigDecimal("2000"))

        assertEquals("ethereum", rule.coin)
    }

    @Test
    fun `list returns rules in the order they were created`() {
        val first = service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))
        val second = service.create("ethereum", Direction.BELOW, BigDecimal("2000"))

        assertEquals(listOf(first, second), service.list())
    }

    @Test
    fun `delete removes the rule and returns true`() {
        val rule = service.create("bitcoin", Direction.ABOVE, BigDecimal("100000"))

        assertTrue(service.delete(rule.id))
        assertTrue(service.list().isEmpty())
    }

    @Test
    fun `delete returns false for an unknown id`() {
        assertFalse(service.delete("does-not-exist"))
    }
}
