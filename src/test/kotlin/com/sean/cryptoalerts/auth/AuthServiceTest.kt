package com.sean.cryptoalerts.auth

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthServiceTest {

    private val encoder = BCryptPasswordEncoder()
    private val auth = AuthService(InMemoryUserRepository(), encoder, Clock.systemUTC(), SimpleMeterRegistry())

    @Test
    fun `register stores a hash, never the password`() {
        val user = auth.register("sean@example.com", "correct-horse-battery")

        assertNotEquals("correct-horse-battery", user.passwordHash)
        assertTrue(encoder.matches("correct-horse-battery", user.passwordHash))
    }

    @Test
    fun `register trims and lowercases the email`() {
        val user = auth.register("  Sean@Example.COM ", "correct-horse-battery")

        assertEquals("sean@example.com", user.email)
    }

    @Test
    fun `registering the same email twice is refused, whatever its case`() {
        auth.register("sean@example.com", "correct-horse-battery")

        val error = assertFailsWith<ResponseStatusException> { auth.register("SEAN@example.com", "another-password") }

        assertEquals(HttpStatus.CONFLICT, error.statusCode)
    }

    @Test
    fun `login returns the user for the right email and password`() {
        val registered = auth.register("sean@example.com", "correct-horse-battery")

        val loggedIn = auth.login("Sean@example.com", "correct-horse-battery")

        assertEquals(registered.id, loggedIn.id)
    }

    @Test
    fun `a wrong password is refused`() {
        auth.register("sean@example.com", "correct-horse-battery")

        val error = assertFailsWith<ResponseStatusException> { auth.login("sean@example.com", "wrong-password") }

        assertEquals(HttpStatus.UNAUTHORIZED, error.statusCode)
    }

    @Test
    fun `a password longer than 72 bytes is refused even if it is under 64 characters`() {
        val emojiPassword = "\uD83D\uDE00".repeat(20) // 20 characters, but 80 bytes

        val error = assertFailsWith<ResponseStatusException> { auth.register("sean@example.com", emojiPassword) }

        assertEquals(HttpStatus.BAD_REQUEST, error.statusCode)
    }

    @Test
    fun `logging in with a password too long to exist is a plain 401`() {
        val error = assertFailsWith<ResponseStatusException> { auth.login("sean@example.com", "x".repeat(100)) }

        assertEquals(HttpStatus.UNAUTHORIZED, error.statusCode)
    }

    @Test
    fun `an unknown email gets the same answer as a wrong password`() {
        auth.register("sean@example.com", "correct-horse-battery")

        val wrongPassword = assertFailsWith<ResponseStatusException> { auth.login("sean@example.com", "nope-nope-nope") }
        val unknownEmail = assertFailsWith<ResponseStatusException> { auth.login("nobody@example.com", "nope-nope-nope") }

        assertEquals(wrongPassword.statusCode, unknownEmail.statusCode)
        assertEquals(wrongPassword.reason, unknownEmail.reason)
    }

    @Test
    fun `findById finds a registered user and nobody else`() {
        val user = auth.register("sean@example.com", "correct-horse-battery")

        assertEquals("sean@example.com", auth.findById(user.id)?.email)
        assertNull(auth.findById("no-such-id"))
    }
}
