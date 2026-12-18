package com.sean.cryptoalerts.monitoring

import com.sean.cryptoalerts.TestProperties
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a real HTTP call to the server got back. */
class MetricsReply(val status: Int, val body: String, val setCookies: List<String>)

/** Sends a plain GET with no cookies, the way Prometheus does. Basic credentials are optional. */
fun scrape(port: Int, path: String, user: String? = null, password: String? = null): MetricsReply {
    val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path")).GET()
    if (user != null) {
        val login = Base64.getEncoder().encodeToString("$user:$password".toByteArray())
        request.header("Authorization", "Basic $login")
    }
    val response = HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    return MetricsReply(response.statusCode(), response.body(), response.headers().allValues("Set-Cookie"))
}

/**
 * The metrics endpoint with credentials configured. These are real HTTP requests, because
 * MockMvc skips the error forwarding that turns a refusal into a 401 answer.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        TestProperties.MEMORY_SESSIONS, TestProperties.NO_REDIS_SESSIONS,
        // Polling stays on, because the price metrics belong to the watcher. No alert exists, so it
        // never calls the real price API.
        "metrics.user=prometheus", "metrics.password=test-only-password",
    ],
)
class MetricsEndpointTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    @Test
    fun `no credentials gets 401`() {
        assertEquals(401, scrape(port, "/actuator/prometheus").status)
    }

    @Test
    fun `a wrong password gets 401`() {
        assertEquals(401, scrape(port, "/actuator/prometheus", "prometheus", "wrong-password").status)
    }

    @Test
    fun `a wrong user name gets 401`() {
        assertEquals(401, scrape(port, "/actuator/prometheus", "someone-else", "test-only-password").status)
    }

    @Test
    fun `the right credentials get the metrics in Prometheus text format`() {
        val reply = scrape(port, "/actuator/prometheus", "prometheus", "test-only-password")

        assertEquals(200, reply.status)
        assertTrue(reply.body.contains("jvm_memory_used_bytes"), "JVM metrics are missing")
        // Our own business metrics are registered at start, so they show up before anything happens.
        for (name in listOf(
            "alerts_added_total", "alerts_fired_total", "alerts_active", "price_fetch_seconds_count",
            "price_fetch_failures_total", "price_cache_hits_total", "price_cache_misses_total", "logins_total",
        )) {
            assertTrue(reply.body.contains(name), "$name is missing from the metrics")
        }
    }

    @Test
    fun `scraping never starts a session`() {
        val reply = scrape(port, "/actuator/prometheus", "prometheus", "test-only-password")

        assertFalse(reply.setCookies.any { it.startsWith("SESSION=") || it.startsWith("XSRF-TOKEN=") }, "${reply.setCookies}")
    }

    @Test
    fun `the main login chain does not accept the metrics credentials`() {
        // The metrics password must not open anything else.
        assertEquals(401, scrape(port, "/api/alerts", "prometheus", "test-only-password").status)
    }

    @Test
    fun `health is still open without credentials`() {
        val reply = scrape(port, "/actuator/health")

        assertEquals(200, reply.status)
        assertTrue(reply.body.contains("UP"))
    }
}

/** With METRICS_USER and METRICS_PASSWORD unset, the endpoint is closed to everybody. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS, TestProperties.NO_REDIS_SESSIONS],
)
class MetricsEndpointWithoutCredentialsTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    @Test
    fun `it refuses a request with no credentials`() {
        assertEquals(401, scrape(port, "/actuator/prometheus").status)
    }

    @Test
    fun `it refuses guessed credentials, even empty and default looking ones`() {
        assertEquals(401, scrape(port, "/actuator/prometheus", "prometheus", "prometheus").status)
        assertEquals(401, scrape(port, "/actuator/prometheus", "admin", "admin").status)
        assertEquals(401, scrape(port, "/actuator/prometheus", "", "").status)
    }

    @Test
    fun `health still works`() {
        assertEquals(200, scrape(port, "/actuator/health").status)
    }
}
