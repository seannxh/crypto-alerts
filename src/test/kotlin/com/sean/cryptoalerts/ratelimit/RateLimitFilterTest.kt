package com.sean.cryptoalerts.ratelimit

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RateLimitFilterTest {

    private val authSettings = BucketSettings(capacity = 2, refillPerMinute = 10)
    private val userSettings = BucketSettings(capacity = 5, refillPerMinute = 60)
    private val limiter = FakeRateLimiter()
    private val filter = RateLimitFilter(limiter, authSettings, userSettings)

    @AfterEach
    fun clearLogin() = SecurityContextHolder.clearContext()

    private fun logIn(userId: String) {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken.authenticated(userId, null, emptyList())
    }

    private class Result(val response: MockHttpServletResponse, val chain: MockFilterChain) {
        val passedThrough get() = chain.request != null
    }

    private fun send(method: String, path: String, remoteAddr: String = "203.0.113.7"): Result {
        val request = MockHttpServletRequest(method, path).apply { this.remoteAddr = remoteAddr }
        val response = MockHttpServletResponse()
        val chain = MockFilterChain()
        filter.doFilter(request, response, chain)
        return Result(response, chain)
    }

    @Test
    fun `an auth request is limited by the client IP with the strict settings`() {
        val result = send("POST", "/api/auth/login", remoteAddr = "198.51.100.9")

        assertTrue(result.passedThrough)
        assertEquals(listOf(FakeRateLimiter.Call("auth", "198.51.100.9", authSettings)), limiter.calls)
        assertEquals("2", result.response.getHeader("X-RateLimit-Limit"))
        assertEquals("1", result.response.getHeader("X-RateLimit-Remaining"))
    }

    @Test
    fun `login, register and csrf are all in the auth scope`() {
        send("GET", "/api/auth/csrf")
        send("POST", "/api/auth/register")
        send("POST", "/api/auth/login")

        assertEquals(listOf("auth", "auth", "auth"), limiter.calls.map { it.scope })
    }

    @Test
    fun `the X-Forwarded-For header is ignored, so it cannot be used to get a fresh bucket`() {
        val request = MockHttpServletRequest("POST", "/api/auth/login").apply {
            remoteAddr = "203.0.113.7"
            addHeader("X-Forwarded-For", "1.2.3.4")
        }

        filter.doFilter(request, MockHttpServletResponse(), MockFilterChain())

        assertEquals("203.0.113.7", limiter.calls.single().id)
    }

    @Test
    fun `an empty bucket gets 429 with Retry-After and a JSON body, and the request goes no further`() {
        limiter.forced = RateLimitDecision(allowed = false, remaining = 0, retryAfterSeconds = 7)

        val result = send("POST", "/api/auth/login")

        assertEquals(429, result.response.status)
        assertEquals("7", result.response.getHeader("Retry-After"))
        assertEquals("0", result.response.getHeader("X-RateLimit-Remaining"))
        assertTrue(result.response.contentType!!.startsWith("application/json"))
        assertTrue(result.response.contentAsString.contains("too_many_requests"))
        assertTrue(result.response.contentAsString.contains("7 seconds"))
        assertTrue(!result.passedThrough)
    }

    @Test
    fun `a logged-in user is limited by user id, never by IP`() {
        logIn("user-42")

        send("GET", "/api/alerts", remoteAddr = "198.51.100.9")
        send("POST", "/api/alerts")
        send("DELETE", "/api/alerts/abc")
        send("GET", "/api/prices")

        assertEquals(4, limiter.calls.size)
        assertTrue(limiter.calls.all { it.scope == "user" && it.id == "user-42" && it.settings == userSettings })
    }

    @Test
    fun `two users on the same IP do not share a bucket`() {
        logIn("alice")
        send("GET", "/api/alerts", remoteAddr = "198.51.100.9")
        logIn("bob")
        send("GET", "/api/alerts", remoteAddr = "198.51.100.9")

        assertEquals(listOf("alice", "bob"), limiter.calls.map { it.id })
    }

    @Test
    fun `a caller who is not logged in is not limited here, because Security answers 401`() {
        val anonymous = AnonymousAuthenticationToken("key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"))
        SecurityContextHolder.getContext().authentication = anonymous

        assertTrue(send("GET", "/api/alerts").passedThrough)
        assertTrue(limiter.calls.isEmpty())
    }

    @Test
    fun `the health check is never limited`() {
        limiter.forced = RateLimitDecision(allowed = false, remaining = 0, retryAfterSeconds = 7)

        val result = send("GET", "/actuator/health")

        assertTrue(result.passedThrough)
        assertEquals(200, result.response.status)
        assertTrue(limiter.calls.isEmpty())
        assertNull(result.response.getHeader("X-RateLimit-Limit"))
    }

    @Test
    fun `when the limiter does not know how many tokens are left, that header is left out`() {
        limiter.forced = RateLimitDecision(allowed = true, remaining = null, retryAfterSeconds = 0)

        val result = send("GET", "/api/auth/csrf")

        assertTrue(result.passedThrough)
        assertNotNull(result.response.getHeader("X-RateLimit-Limit"))
        assertNull(result.response.getHeader("X-RateLimit-Remaining"))
    }
}
