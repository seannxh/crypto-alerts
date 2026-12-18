package com.sean.cryptoalerts.alert

import com.sean.cryptoalerts.TestDatabase
import com.sean.cryptoalerts.auth.JdbcUserRepository
import com.sean.cryptoalerts.auth.User
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.simple.JdbcClient
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the real SQL against a real PostgreSQL, with the real migrations. */
class JdbcAlertRepositoryTest {

    private val jdbc = JdbcClient.create(TestDatabase.freshDataSource())
    private val alerts = JdbcAlertRepository(jdbc)
    private val users = JdbcUserRepository(jdbc)

    private fun now(): Instant = Instant.now().truncatedTo(ChronoUnit.MICROS)

    private fun newUser(): String {
        val user = User(UUID.randomUUID().toString(), "${UUID.randomUUID()}@example.com", "hash", now())
        assertTrue(users.saveIfAbsent(user))
        return user.id
    }

    private fun rule(
        userId: String,
        coin: String = "bitcoin",
        direction: Direction = Direction.ABOVE,
        price: String = "100000",
        createdAt: Instant = now(),
    ) = AlertRule(UUID.randomUUID().toString(), userId, coin, direction, BigDecimal(price), AlertStatus.ACTIVE, createdAt)

    @Test
    fun `an added alert is read back exactly as it was stored`() {
        val user = newUser()
        val rule = rule(user, coin = "ethereum", direction = Direction.BELOW, price = "2000")

        alerts.add(rule)

        assertEquals(listOf(rule), alerts.findByUserId(user))
    }

    @Test
    fun `a user's alerts come back oldest first`() {
        val user = newUser()
        val base = now()
        val newest = alerts.add(rule(user, coin = "c", createdAt = base.plusSeconds(20)))
        val oldest = alerts.add(rule(user, coin = "a", createdAt = base))
        val middle = alerts.add(rule(user, coin = "b", createdAt = base.plusSeconds(10)))

        assertEquals(listOf(oldest, middle, newest), alerts.findByUserId(user))
    }

    @Test
    fun `one user never sees another user's alerts`() {
        val alice = newUser()
        val bob = newUser()
        alerts.add(rule(alice))

        assertTrue(alerts.findByUserId(bob).isEmpty())
    }

    @Test
    fun `very small and very large prices keep every digit`() {
        val user = newUser()
        val tiny = alerts.add(rule(user, price = "0.000000000000000001"))
        val huge = alerts.add(rule(user, price = "12345678901234567890.123456789012345678"))

        val stored = alerts.findByUserId(user).associateBy { it.id }
        assertEquals(0, tiny.targetPrice.compareTo(stored.getValue(tiny.id).targetPrice))
        assertEquals(0, huge.targetPrice.compareTo(stored.getValue(huge.id).targetPrice))
    }

    @Test
    fun `a round price comes back without trailing zeros or scientific notation`() {
        val user = newUser()
        alerts.add(rule(user, price = "100000"))

        assertEquals("100000", alerts.findByUserId(user).single().targetPrice.toString())
    }

    @Test
    fun `findActive leaves out alerts that have fired`() {
        val user = newUser()
        val waiting = alerts.add(rule(user, coin = "ethereum"))
        val fired = alerts.add(rule(user, coin = "bitcoin"))
        alerts.markTriggered(fired.id, BigDecimal("150000"), now())

        assertEquals(listOf(waiting.id), alerts.findActive().map { it.id })
    }

    @Test
    fun `countActiveByUserId counts only that user's active alerts`() {
        val alice = newUser()
        val bob = newUser()
        alerts.add(rule(alice))
        alerts.add(rule(alice))
        val fired = alerts.add(rule(alice))
        alerts.add(rule(bob))
        alerts.markTriggered(fired.id, BigDecimal("1"), now())

        assertEquals(2, alerts.countActiveByUserId(alice))
        assertEquals(1, alerts.countActiveByUserId(bob))
        assertEquals(0, alerts.countActiveByUserId(UUID.randomUUID().toString()))
    }

    @Test
    fun `markTriggered records the price and time, and works only once`() {
        val user = newUser()
        val rule = alerts.add(rule(user))
        val at = now()

        val fired = alerts.markTriggered(rule.id, BigDecimal("100500.25"), at)

        assertNotNull(fired)
        assertEquals(AlertStatus.TRIGGERED, fired.status)
        assertEquals(at, fired.triggeredAt)
        assertEquals(BigDecimal("100500.25"), fired.triggeredPrice)
        assertNull(alerts.markTriggered(rule.id, BigDecimal("999999"), now()))
        assertEquals(BigDecimal("100500.25"), alerts.findByUserId(user).single().triggeredPrice)
    }

    @Test
    fun `markTriggered returns null for an unknown alert`() {
        assertNull(alerts.markTriggered(UUID.randomUUID().toString(), BigDecimal.ONE, now()))
        assertNull(alerts.markTriggered("not-a-uuid", BigDecimal.ONE, now()))
    }

    @Test
    fun `when several price checks race to fire one alert, exactly one wins`() {
        val user = newUser()
        val rule = alerts.add(rule(user))
        val racers = 8
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(racers)

        val results = (1..racers).map {
            pool.submit<AlertRule?> {
                gate.await()
                alerts.markTriggered(rule.id, BigDecimal("100500"), now())
            }
        }
        gate.countDown()
        val winners = results.mapNotNull { it.get() }
        pool.shutdown()

        assertEquals(1, winners.size)
    }

    @Test
    fun `a user can delete their own alert and nobody else's`() {
        val alice = newUser()
        val bob = newUser()
        val rule = alerts.add(rule(alice))

        assertFalse(alerts.deleteByIdAndUserId(rule.id, bob))
        assertEquals(1, alerts.findByUserId(alice).size)
        assertTrue(alerts.deleteByIdAndUserId(rule.id, alice))
        assertTrue(alerts.findByUserId(alice).isEmpty())
    }

    @Test
    fun `deleting an alert that does not exist, or has a nonsense id, just says no`() {
        val user = newUser()

        assertFalse(alerts.deleteByIdAndUserId(UUID.randomUUID().toString(), user))
        assertFalse(alerts.deleteByIdAndUserId("not-a-uuid", user))
        assertFalse(alerts.deleteByIdAndUserId("'; DROP TABLE alerts; --", user))
        assertTrue(alerts.findByUserId(user).isEmpty())
    }

    @Test
    fun `the database refuses an alert for a user that does not exist`() {
        assertFailsWith<DataIntegrityViolationException> {
            alerts.add(rule(UUID.randomUUID().toString()))
        }
    }

    @Test
    fun `the database refuses a target price of zero or less`() {
        val user = newUser()

        assertFailsWith<DataIntegrityViolationException> { alerts.add(rule(user, price = "0")) }
        assertFailsWith<DataIntegrityViolationException> { alerts.add(rule(user, price = "-5")) }
    }

    @Test
    fun `deleting a user deletes their alerts too`() {
        val user = newUser()
        alerts.add(rule(user))

        jdbc.sql("DELETE FROM users WHERE id = :id").param("id", UUID.fromString(user)).update()

        assertTrue(alerts.findByUserId(user).isEmpty())
    }

    @Test
    fun `only a new, active alert can be added`() {
        val user = newUser()

        assertFailsWith<IllegalArgumentException> {
            alerts.add(rule(user).copy(status = AlertStatus.TRIGGERED, triggeredAt = now()))
        }
    }
}
