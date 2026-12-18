package com.sean.cryptoalerts.alert

import com.sean.cryptoalerts.idempotency.FakeIdempotencyStore
import com.sean.cryptoalerts.idempotency.IdempotencyRecord
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlertCreationServiceTest {

    private val user = "user-1"

    private val store = FakeIdempotencyStore()
    private val alerts = AlertService(InMemoryAlertRepository(), AlertNotifier { }, Clock.systemUTC(), SimpleMeterRegistry())
    private val creation = AlertCreationService(alerts, store, JsonMapper.builder().findAndAddModules().build())

    private val hundredK = BigDecimal("100000")

    @Test
    fun `without a key every request creates a new alert`() {
        creation.create(user, null, "bitcoin", Direction.ABOVE, hundredK)
        creation.create(user, null, "bitcoin", Direction.ABOVE, hundredK)

        assertEquals(2, alerts.list(user).size)
        assertTrue(store.keys.isEmpty())
    }

    @Test
    fun `the first request with a key creates the alert and saves the answer`() {
        val result = creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)

        assertFalse(result.replayed)
        assertEquals(setOf("user-1:key-1"), store.keys)
        assertEquals(1, alerts.list(user).size)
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
        val alice = creation.create("alice", "shared-key", "bitcoin", Direction.ABOVE, hundredK)

        val bob = creation.create("bob", "shared-key", "bitcoin", Direction.ABOVE, hundredK)

        assertFalse(bob.replayed)
        assertTrue(alice.rule.id != bob.rule.id)
        assertEquals("bob", bob.rule.userId)
        assertEquals(1, alerts.list("alice").size)
        assertEquals(1, alerts.list("bob").size)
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
    fun `a key whose first request is still running is refused with a conflict`() {
        val fingerprint = AlertCreationService.fingerprintOf("bitcoin", Direction.ABOVE, hundredK)
        store.claim("user-1:key-1", fingerprint)

        val error = assertFailsWith<ResponseStatusException> {
            creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)
        }

        assertEquals(HttpStatus.CONFLICT, error.statusCode)
        assertTrue(alerts.list(user).isEmpty())
    }

    @Test
    fun `when the store is down the request fails and creates nothing`() {
        store.down = true

        val error = assertFailsWith<ResponseStatusException> {
            creation.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK)
        }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.statusCode)
        assertTrue(alerts.list(user).isEmpty())
    }

    @Test
    fun `a failed creation gives the key back so the client can retry`() {
        val brokenRepository = object : AlertRepository by InMemoryAlertRepository() {
            override fun save(rule: AlertRule): AlertRule = error("database is down")
        }
        val broken = AlertCreationService(
            AlertService(brokenRepository, AlertNotifier { }, Clock.systemUTC(), SimpleMeterRegistry()),
            store,
            JsonMapper.builder().findAndAddModules().build(),
        )

        assertFailsWith<IllegalStateException> { broken.create(user, "key-1", "bitcoin", Direction.ABOVE, hundredK) }

        assertTrue(store.keys.isEmpty())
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

        val record: IdempotencyRecord? = store.claim("user-1:key-1", "anything")

        assertEquals(AlertCreationService.fingerprintOf("bitcoin", Direction.ABOVE, hundredK), record?.fingerprint)
    }
}
