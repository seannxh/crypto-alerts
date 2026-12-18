package com.sean.cryptoalerts.ratelimit

import com.sean.cryptoalerts.UsesDatabase
import com.sean.cryptoalerts.TestProperties
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real HTTP through the whole app: Spring Security first, then the rate limit filter. A fake limiter
 * replaces Redis, so no Redis is needed, but everything else (filter order, the login check, the
 * answer Spring sends) is real. The limits are small so the test is short.
 */
@UsesDatabase
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS,
        TestProperties.NO_REDIS_SESSIONS, TestProperties.INSECURE_COOKIE,
        "alerts.rate-limit.auth.capacity=5", "alerts.rate-limit.user.capacity=3",
    ],
)
class RateLimitRealHttpTest {

    @TestConfiguration
    class FakeLimiterConfig {
        @Bean
        @Primary
        fun fakeRateLimiter() = FakeRateLimiter()
    }

    @Value("\${local.server.port}")
    private var port: Int = 0

    @Autowired
    private lateinit var limiter: FakeRateLimiter

    @BeforeEach
    fun freshBuckets() = limiter.clear()

    private class Reply(val status: Int, val body: String, val retryAfter: String?, val remaining: String?)

    private inner class Browser {
        val cookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)
        private val client = HttpClient.newBuilder().cookieHandler(cookies).build()

        fun get(path: String): Reply = send(HttpRequest.newBuilder(URI.create("http://localhost:$port$path")).GET())

        fun post(path: String, json: String): Reply {
            val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
            cookies.cookieStore.cookies.firstOrNull { it.name == "XSRF-TOKEN" }?.let { request.header("X-XSRF-TOKEN", it.value) }
            return send(request)
        }

        private fun send(request: HttpRequest.Builder): Reply {
            val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
            return Reply(
                response.statusCode(), response.body(),
                response.headers().firstValue("Retry-After").orElse(null),
                response.headers().firstValue("X-RateLimit-Remaining").orElse(null),
            )
        }
    }

    private fun credentials(email: String, password: String) = """{"email":"$email","password":"$password"}"""

    @Test
    fun `after the allowed number of login attempts the next one gets 429`() {
        val browser = Browser()
        // Fetching the CSRF cookie takes one of the 5 tokens, so 4 login attempts are left.
        assertEquals(204, browser.get("/api/auth/csrf").status)
        val attempt = credentials("ghost@example.com", "nope-nope-nope")

        repeat(4) { assertEquals(401, browser.post("/api/auth/login", attempt).status) }
        val refused = browser.post("/api/auth/login", attempt)

        assertEquals(429, refused.status)
        assertEquals("6", refused.retryAfter)
        assertTrue(refused.body.contains("too_many_requests"), refused.body)
    }

    @Test
    fun `a logged-in user is limited by user id on the alerts API`() {
        val browser = Browser()
        browser.get("/api/auth/csrf")
        val email = "${UUID.randomUUID()}@example.com"
        assertEquals(201, browser.post("/api/auth/register", credentials(email, "correct-horse-battery")).status)
        assertEquals(200, browser.post("/api/auth/login", credentials(email, "correct-horse-battery")).status)

        val replies = (1..4).map { browser.get("/api/alerts") }

        assertEquals(listOf(200, 200, 200, 429), replies.map { it.status })
        assertEquals("2", replies.first().remaining)
        // The user bucket is separate from the IP bucket used by the auth endpoints.
        assertEquals(200, browser.get("/api/auth/me").status)
    }

    @Test
    fun `a caller who is not logged in still gets 401 from the alerts API, never 429`() {
        repeat(6) { assertEquals(401, Browser().get("/api/alerts").status) }
    }

    @Test
    fun `the health check is not limited`() {
        repeat(10) { assertEquals(200, Browser().get("/actuator/health").status) }
    }
}
