package com.sean.cryptoalerts.alert

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlertServiceTest {

    private val user = "user-1"

    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val service = AlertService(
        repository = InMemoryAlertRepository(),
        notifier = AlertNotifier { },
        clock = Clock.fixed(now, ZoneOffset.UTC),
        meters = SimpleMeterRegistry(),
    )

    @Test
    fun `create stores an active rule with the current time`() {
        val rule = service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        assertEquals(AlertStatus.ACTIVE, rule.status)
        assertEquals(now, rule.createdAt)
        assertEquals(Direction.ABOVE, rule.direction)
        assertEquals(BigDecimal("100000"), rule.targetPrice)
    }

    @Test
    fun `create trims and lowercases the coin`() {
        val rule = service.create(user, "  Ethereum ", Direction.BELOW, BigDecimal("2000"))

        assertEquals("ethereum", rule.coin)
    }

    @Test
    fun `list returns rules in the order they were created`() {
        val first = service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        val second = service.create(user, "ethereum", Direction.BELOW, BigDecimal("2000"))

        assertEquals(listOf(first, second), service.list(user))
    }

    @Test
    fun `delete removes the rule and returns true`() {
        val rule = service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        assertTrue(service.delete(user, rule.id))
        assertTrue(service.list(user).isEmpty())
    }

    @Test
    fun `delete returns false for an unknown id`() {
        assertFalse(service.delete(user, "does-not-exist"))
    }

    @Test
    fun `a user cannot have more than the allowed number of active alerts`() {
        repeat(AlertService.MAX_ACTIVE_ALERTS_PER_USER) {
            service.create(user, "coin-$it", Direction.ABOVE, BigDecimal("1"))
        }

        val error = assertFailsWith<ResponseStatusException> {
            service.create(user, "one-too-many", Direction.ABOVE, BigDecimal("1"))
        }

        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, error.statusCode)
        // The limit is per user, so someone else is not affected.
        service.create("user-2", "bitcoin", Direction.ABOVE, BigDecimal("1"))
    }

    @Test
    fun `deleting an alert frees a slot under the limit`() {
        val first = service.create(user, "coin-0", Direction.ABOVE, BigDecimal("1"))
        repeat(AlertService.MAX_ACTIVE_ALERTS_PER_USER - 1) {
            service.create(user, "coin-${it + 1}", Direction.ABOVE, BigDecimal("1"))
        }

        service.delete(user, first.id)

        service.create(user, "replacement", Direction.ABOVE, BigDecimal("1"))
    }

    @Test
    fun `alerts that already fired do not count towards the limit`() {
        repeat(AlertService.MAX_ACTIVE_ALERTS_PER_USER) {
            service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("1"))
        }
        service.evaluate(mapOf("bitcoin" to BigDecimal("100")))

        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("1000"))
    }

    @Test
    fun `a user only sees their own alerts`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        service.create("user-2", "ethereum", Direction.BELOW, BigDecimal("2000"))

        assertEquals(listOf("bitcoin"), service.list(user).map { it.coin })
        assertEquals(listOf("ethereum"), service.list("user-2").map { it.coin })
    }

    @Test
    fun `a user cannot delete someone else's alert`() {
        val rule = service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        assertFalse(service.delete("user-2", rule.id))
        assertEquals(1, service.list(user).size)
    }

    @Test
    fun `the price checker still watches every user's alerts`() {
        service.create(user, "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        service.create("user-2", "ethereum", Direction.BELOW, BigDecimal("2000"))

        assertEquals(setOf("bitcoin", "ethereum"), service.activeCoins())
    }
}
