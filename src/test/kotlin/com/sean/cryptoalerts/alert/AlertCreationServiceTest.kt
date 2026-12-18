package com.sean.cryptoalerts.alert

import com.sean.cryptoalerts.TestDatabase
import com.sean.cryptoalerts.auth.JdbcUserRepository
import com.sean.cryptoalerts.auth.User
import com.sean.cryptoalerts.idempotency.IdempotencyRecord
import com.sean.cryptoalerts.idempotency.IdempotencyStore
import com.sean.cryptoalerts.idempotency.JdbcIdempotencyStore
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Runs the whole idempotency flow on a real PostgreSQL, because the point of it is the database
 * transaction: the alert and its key are saved together or not at all.
 */
class AlertCreationServiceTest {

    private val dataSource = TestDatabase.freshDataSource()
    private val jdbc = JdbcClient.create(dataSource)
    private val transaction = TransactionTemplate(DataSourceTransactionManager(dataSource))
    private val json = JsonMapper.builder().findAndAddModules().build()

    private val alertRepository = JdbcAlertRepository(jdbc)
    private val store = JdbcIdempotencyStore(jdbc, Clock.systemUTC())
    private val alerts = AlertService(alertRepository, AlertNotifier { }, Clock.systemUTC())
    private val creation = AlertCreationService(alerts, store, json, transaction)

    private val users = JdbcUserRepository(jdbc)
    private val user = newUser()

    private val hundredK = BigDecimal("100000")

    private fun newUser(): String {
        val user = User(UUID.randomUUID().toString(), "${UUID.randomUUID()}@example.com", "hash", Instant.now())
        assertTrue(users.saveIfAbsent(user))
        return user.id
    }

    private fun savedKeys(): Int = jdbc.sql("SELECT count(*) FROM idempotency_keys").query(Int::class.java).single()

    @Test
    fun `without a key every request creates a new alert`() {
        creation.create(user, null, "bitcoin", Direction.ABOVE, hundredK)
        creation.create(user, null, "bitcoin", Direction.ABOVE, hundredK)

        assertEquals(2, alerts.list(user).size)
        assertEquals(0, savedKeys())
    }

    @Test
    fun `the first request with a key creates the alert and saves the answer`() {
        val result = creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        assertFalse(result.replayed)
        assertEquals(1, savedKeys())
        assertEquals(listOf(result.rule), alerts.list(user))
    }

    @Test
    fun `a retry with the same key returns the same alert and creates no second one`() {
        val first = creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        val retry = creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        assertTrue(retry.replayed)
        assertEquals(first.rule, retry.rule)
        assertEquals(1, alerts.list(user).size)
    }

    @Test
    fun `tidying means the same request written differently is still a retry`() {
        creation.create(user, "key-1", "bitcoin", Direction.ABOVE, BigDecimal("100000"))

        val retry = creation.create(user, "key-1", " Bitcoin ", Direction.ABOVE, BigDecimal("100000.00"))

        assertTrue(retry.replayed)
        assertEquals(1, alerts.list(user).size)
    }

    @Test
    fun `two users can use the same key without seeing each other's results`() {
        val bobId = newUser()
        val alice = creation.create(user, "shared-key", "bitcoin", Direction.ABOVE, hundredK)

        val bob = creation.create(bobId, "shared-key", "bitcoin", Direction.ABOVE, hundredK)

        assertFalse(bob.replayed)
        assertTrue(alice.rule.id != bob.rule.id)
        assertEquals(bobId, bob.rule.userId)
        assertEquals(1, alerts.list(user).size)
        assertEquals(1, alerts.list(bobId).size)
    }

    @Test
    fun `the same key with a different request is refused`() {
        creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        val error = assertFailsWith<ResponseStatusException> {
            creation.create(user, "key-1", "bitcoin", Direction.ABOVE, BigDecimal("200000"))
        }

        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, error.statusCode)
        assertEquals(1, alerts.list(user).size)
    }

    @Test
    fun `a failed creation leaves no key behind, so the client can retry`() {
        repeat(AlertService.MAX_ACTIVE_ALERTS_PER_USER) { creation.create(user, null, "coin$it", Direction.ABOVE, hundredK) }

        val error = assertFailsWith<ResponseStatusException> {
            creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)
        }

        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, error.statusCode)
        assertEquals(0, savedKeys())
    }

    @Test
    fun `if saving the answer fails, the alert is undone too`() {
        // This is the gap the transaction closes: the alert was created, then the app failed
        // before the key was saved. Now neither survives, so a retry starts clean.
        val failing = object : IdempotencyStore by store {
            override fun complete(userId: String, key: String, response: String) = error("crash before the key is saved")
        }
        val broken = AlertCreationService(alerts, failing, json, transaction)

        assertFailsWith<IllegalStateException> { broken.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK) }

        assertTrue(alerts.list(user).isEmpty())
        assertEquals(0, savedKeys())

        val retry = creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)
        assertFalse(retry.replayed)
        assertEquals(1, alerts.list(user).size)
    }

    @Test
    fun `when several identical requests arrive at once, exactly one alert is created`() {
        val racers = 8
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(racers)

        val results = (1..racers).map {
            pool.submit<AlertCreationService.Result> {
                gate.await()
                creation.create(user, "same-key", "bitcoin", Direction.ABOVE, hundredK)
            }
        }
        gate.countDown()
        val outcomes = results.map { it.get() }
        pool.shutdown()

        assertEquals(1, alerts.list(user).size)
        assertEquals(1, outcomes.count { !it.replayed })
        assertEquals(1, outcomes.map { it.rule.id }.toSet().size)
    }

    @Test
    fun `a badly shaped key is refused`() {
        for (key in listOf("", "has space", "x".repeat(101))) {
            val error = assertFailsWith<ResponseStatusException> {
                creation.create(user, key, "bitcoin", Direction.ABOVE, hundredK)
            }
            assertEquals(HttpStatus.BAD_REQUEST, error.statusCode)
        }
    }

    @Test
    fun `the saved record keeps the fingerprint of the request`() {
        creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        val record: IdempotencyRecord? = transaction.execute { store.claim(user, "key-1", "anything") }

        assertEquals(AlertCreationService.fingerprintOf("bitcoin", Direction.ABOVE, hundredK), record?.fingerprint)
    }

    @Test
    fun `the cleanup removes old keys and keeps recent ones`() {
        creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        assertEquals(0, store.deleteCreatedBefore(Instant.now().minusSeconds(3600)))
        assertEquals(1, savedKeys())
        assertEquals(1, store.deleteCreatedBefore(Instant.now().plusSeconds(60)))
        assertEquals(0, savedKeys())
    }
}
