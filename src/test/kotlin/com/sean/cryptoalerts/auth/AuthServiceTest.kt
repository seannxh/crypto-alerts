package com.sean.cryptoalerts.auth

import com.nimbusds.jose.jwk.source.ImmutableSecret
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AuthServiceTest {

    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "HmacSHA256")
    private val encoder = BCryptPasswordEncoder()
    private val decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build().apply {
        setJwtValidator(JwtValidators.createDefaultWithIssuer(TokenService.ISSUER))
    }

    private fun serviceWith(clock: Clock = Clock.systemUTC()) = AuthService(
        users = InMemoryUserRepository(),
        passwordEncoder = encoder,
        tokens = TokenService(NimbusJwtEncoder(ImmutableSecret(key)), clock, ttlMinutes = 60),
        clock = clock,
    )

    private val auth = serviceWith()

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
    fun `login returns a token for the user with the right lifetime`() {
        val user = auth.register("sean@example.com", "correct-horse-battery")

        val token = auth.login("Sean@example.com", "correct-horse-battery")

        assertEquals(user.id, decoder.decode(token.value).subject)
        assertEquals(3600, token.expiresInSeconds)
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
    fun `an expired token is rejected`() {
        val longAgo = Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC)
        val oldAuth = serviceWith(longAgo)
        oldAuth.register("sean@example.com", "correct-horse-battery")

        val token = oldAuth.login("sean@example.com", "correct-horse-battery")

        assertFailsWith<BadJwtException> { decoder.decode(token.value) }
    }

    @Test
    fun `a token signed with a different secret is rejected`() {
        auth.register("sean@example.com", "correct-horse-battery")
        val token = auth.login("sean@example.com", "correct-horse-battery")
        val otherDecoder = NimbusJwtDecoder
            .withSecretKey(SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "HmacSHA256"))
            .macAlgorithm(MacAlgorithm.HS256).build()

        assertFailsWith<BadJwtException> { otherDecoder.decode(token.value) }
    }
}
