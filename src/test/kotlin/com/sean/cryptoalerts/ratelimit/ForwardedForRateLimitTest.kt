package com.sean.cryptoalerts.ratelimit

import com.sean.cryptoalerts.TestProperties
import com.sean.cryptoalerts.UsesDatabase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals

private const val AUTH_LIMIT = "alerts.rate-limit.auth.capacity=2"

/** Asks for the CSRF cookie (one "auth" token each time) as if the request came from [forwardedFor]. */
private fun hit(port: Int, forwardedFor: String): Int {
    val request = HttpRequest.newBuilder(URI.create("http://localhost:$port/api/auth/csrf"))
        .header("X-Forwarded-For", forwardedFor)
        .GET()
        .build()
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
}

@TestConfiguration
class ForwardedForLimiterConfig {
    @Bean
    @Primary
    fun fakeRateLimiter() = FakeRateLimiter()
}

/**
 * Production setup (FORWARD_HEADERS=native): the request comes from the proxy, which here is this
 * test on localhost, and the real client's address arrives in X-Forwarded-For. Each real client gets
 * their own limit, instead of everyone sharing the proxy's.
 */
@Import(ForwardedForLimiterConfig::class)
@UsesDatabase
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS,
        TestProperties.NO_REDIS_SESSIONS, TestProperties.INSECURE_COOKIE,
        AUTH_LIMIT, "server.forward-headers-strategy=native",
    ],
)
class BehindProxyRateLimitTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    @Autowired
    private lateinit var limiter: FakeRateLimiter

    @BeforeEach
    fun freshBuckets() = limiter.clear()

    @Test
    fun `behind the proxy each real client has their own limit`() {
        assertEquals(204, hit(port, "203.0.113.7"))
        assertEquals(204, hit(port, "203.0.113.7"))
        assertEquals(429, hit(port, "203.0.113.7"))

        // A different person behind the same proxy is not affected.
        assertEquals(204, hit(port, "203.0.113.8"))
    }
}

/**
 * The default, when the app is reached directly: X-Forwarded-For is ignored, because anyone could
 * type a fake one. Changing it must not give a fresh limit.
 */
@Import(ForwardedForLimiterConfig::class)
@UsesDatabase
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS,
        TestProperties.NO_REDIS_SESSIONS, TestProperties.INSECURE_COOKIE,
        AUTH_LIMIT,
    ],
)
class DirectRateLimitTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    @Autowired
    private lateinit var limiter: FakeRateLimiter

    @BeforeEach
    fun freshBuckets() = limiter.clear()

    @Test
    fun `a faked X-Forwarded-For does not give a fresh limit`() {
        assertEquals(204, hit(port, "203.0.113.7"))
        assertEquals(204, hit(port, "203.0.113.8"))
        assertEquals(429, hit(port, "203.0.113.9"))
    }
}
