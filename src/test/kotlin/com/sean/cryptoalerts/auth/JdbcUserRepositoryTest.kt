package com.sean.cryptoalerts.auth

import com.sean.cryptoalerts.TestDatabase
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.simple.JdbcClient
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the real SQL against a real PostgreSQL, with the real migrations. */
class JdbcUserRepositoryTest {

    private val users = JdbcUserRepository(JdbcClient.create(TestDatabase.freshDataSource()))

    private fun user(email: String = "${UUID.randomUUID()}@example.com") =
        User(UUID.randomUUID().toString(), email, "\$2a\$10\$abcdefghijklmnopqrstuv", Instant.now().truncatedTo(ChronoUnit.MICROS))

    @Test
    fun `a saved user is found by email and by id, exactly as stored`() {
        val user = user()

        assertTrue(users.saveIfAbsent(user))

        assertEquals(user, users.findByEmail(user.email))
        assertEquals(user, users.findById(user.id))
    }

    @Test
    fun `a second user with the same email is refused and the first is kept`() {
        val first = user("sean@example.com")
        val second = user("sean@example.com")

        assertTrue(users.saveIfAbsent(first))
        assertFalse(users.saveIfAbsent(second))

        assertEquals(first.id, users.findByEmail("sean@example.com")?.id)
    }

    @Test
    fun `when several sign-ups race with the same email, exactly one wins`() {
        val racers = 8
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(racers)

        val results = (1..racers).map {
            pool.submit<Boolean> {
                gate.await()
                users.saveIfAbsent(user("same@example.com"))
            }
        }
        gate.countDown()
        val winners = results.count { it.get() }
        pool.shutdown()

        assertEquals(1, winners)
    }

    @Test
    fun `an unknown email or id finds nobody`() {
        assertNull(users.findByEmail("nobody@example.com"))
        assertNull(users.findById(UUID.randomUUID().toString()))
    }

    @Test
    fun `an id that is not a UUID finds nobody instead of failing`() {
        assertNull(users.findById("not-a-uuid"))
        assertNull(users.findById("' OR 1=1 --"))
    }

    @Test
    fun `an email is looked up as plain text, never as SQL`() {
        users.saveIfAbsent(user("real@example.com"))

        assertNull(users.findByEmail("' OR '1'='1"))
    }
}
