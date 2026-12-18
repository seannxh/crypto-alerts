package com.sean.cryptoalerts.auth

import com.sean.cryptoalerts.UsesDatabase
import com.sean.cryptoalerts.TestProperties
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Sends real HTTP requests, with real cookies, to a running server. The in-memory MockMvc tests
 * skip two things that matter: the step where Spring forwards errors to "/error" (which once
 * turned every error for a logged-out caller into a 401), and the cookies themselves.
 */
@UsesDatabase
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS,
        TestProperties.NO_REDIS_SESSIONS, TestProperties.INSECURE_COOKIE, TestProperties.NO_RATE_LIMIT,
    ],
)
class RealHttpSessionFlowTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    private class Reply(val status: Int, val body: String, val setCookies: List<String>)

    /** A tiny browser: it keeps cookies between requests and copies the CSRF cookie into its header. */
    private inner class Browser {
        val cookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)
        private val client = HttpClient.newBuilder().cookieHandler(cookies).build()

        fun cookie(name: String): String? = cookies.cookieStore.cookies.firstOrNull { it.name == name }?.value

        fun get(path: String): Reply = send(HttpRequest.newBuilder(URI.create("http://localhost:$port$path")).GET())

        fun post(path: String, json: String = "{}", withCsrf: Boolean = true): Reply {
            val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
            if (withCsrf) cookie("XSRF-TOKEN")?.let { request.header("X-XSRF-TOKEN", it) }
            return send(request)
        }

        /** Sends a request exactly as built, without adding the CSRF header for you. */
        fun sendRaw(request: HttpRequest.Builder): Reply = send(request)

        private fun send(request: HttpRequest.Builder): Reply {
            val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
            return Reply(response.statusCode(), response.body(), response.headers().allValues("Set-Cookie"))
        }
    }

    /** A browser that has already picked up its CSRF cookie, like a web app does on load. */
    private fun browser() = Browser().also { assertEquals(204, it.get("/api/auth/csrf").status) }

    private fun newEmail() = "${UUID.randomUUID()}@example.com"
    private fun credentials(email: String, password: String = "correct-horse-battery") =
        """{"email":"$email","password":"$password"}"""

    @Test
    fun `registering with a short password gets 400, not 401`() {
        assertEquals(400, browser().post("/api/auth/register", credentials("a@example.com", "short")).status)
    }

    @Test
    fun `registering the same email twice gets 409, not 401`() {
        val browser = browser()
        val body = credentials(newEmail())

        assertEquals(201, browser.post("/api/auth/register", body).status)
        assertEquals(409, browser.post("/api/auth/register", body).status)
    }

    @Test
    fun `a wrong password gets 401`() {
        assertEquals(401, browser().post("/api/auth/login", credentials("ghost@example.com", "nope-nope-nope")).status)
    }

    @Test
    fun `a locked endpoint answers 401 without a session`() {
        assertEquals(401, Browser().get("/api/alerts").status)
    }

    @Test
    fun `a POST without the CSRF header is refused`() {
        val browser = browser()

        assertEquals(403, browser.post("/api/auth/register", credentials(newEmail()), withCsrf = false).status)
    }

    @Test
    fun `the whole flow works with cookies, and logout kills the session at once`() {
        val browser = browser()
        val email = newEmail()

        assertEquals(201, browser.post("/api/auth/register", credentials(email)).status)
        assertEquals(401, browser.get("/api/alerts").status)

        val login = browser.post("/api/auth/login", credentials(email))
        assertEquals(200, login.status)
        val sessionCookie = login.setCookies.first { it.startsWith("SESSION=") }
        // HttpOnly: page scripts cannot read the session cookie. SameSite: other sites cannot ride on it.
        assertTrue(sessionCookie.contains("HttpOnly", ignoreCase = true), sessionCookie)
        assertTrue(sessionCookie.contains("SameSite=Lax", ignoreCase = true), sessionCookie)

        assertTrue(browser.get("/api/auth/me").body.contains(email))
        val alert = """{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}"""
        assertEquals(201, browser.post("/api/alerts", alert).status)
        assertTrue(browser.get("/api/alerts").body.contains("bitcoin"))

        val sessionValue = browser.cookie("SESSION")
        assertNotNull(sessionValue)
        assertEquals(200, browser.post("/api/auth/logout").status)

        // Someone who stole the cookie before logout gets nothing from it now.
        val thief = Browser()
        thief.cookies.cookieStore.add(
            URI.create("http://localhost"),
            java.net.HttpCookie("SESSION", sessionValue).apply { path = "/" },
        )
        assertEquals(401, thief.get("/api/alerts").status)
        assertEquals(401, browser.get("/api/alerts").status)
    }

    @Test
    fun `login hands out a fresh CSRF token, so one planted beforehand is useless`() {
        val browser = browser()
        val email = newEmail()
        browser.post("/api/auth/register", credentials(email))
        val tokenBeforeLogin = browser.cookie("XSRF-TOKEN")
        assertNotNull(tokenBeforeLogin)

        val login = browser.post("/api/auth/login", credentials(email))

        assertEquals(200, login.status)
        val tokenAfterLogin = browser.cookie("XSRF-TOKEN")
        assertNotNull(tokenAfterLogin)
        assertNotEquals(tokenBeforeLogin, tokenAfterLogin)

        // Sending the old value in the header, with the new one in the cookie, is refused.
        val stale = HttpRequest.newBuilder(URI.create("http://localhost:$port/api/auth/logout"))
            .header("X-XSRF-TOKEN", tokenBeforeLogin)
            .POST(HttpRequest.BodyPublishers.noBody())
        assertEquals(403, browser.sendRaw(stale).status)
        // The current one works.
        assertEquals(200, browser.post("/api/auth/logout").status)
    }

    @Test
    fun `the CSRF cookie is marked SameSite Lax`() {
        val csrfCookie = Browser().get("/api/auth/csrf").setCookies.first { it.startsWith("XSRF-TOKEN=") }

        assertTrue(csrfCookie.contains("SameSite=Lax", ignoreCase = true), csrfCookie)
    }

    @Test
    fun `a session id planted before login is not adopted`() {
        val browser = browser()
        val email = newEmail()
        browser.post("/api/auth/register", credentials(email))
        // An attacker gets the victim's browser to hold a session id the attacker chose.
        browser.cookies.cookieStore.add(
            URI.create("http://localhost"),
            java.net.HttpCookie("SESSION", "planted-by-attacker").apply { path = "/" },
        )

        val login = browser.post("/api/auth/login", credentials(email))

        assertEquals(200, login.status)
        // The server must hand out a brand new session id and not keep the planted one.
        val newSessionCookie = login.setCookies.first { it.startsWith("SESSION=") }
        assertNotEquals("SESSION=planted-by-attacker", newSessionCookie.substringBefore(";"))
        // And the planted id opens nothing.
        val attacker = Browser()
        attacker.cookies.cookieStore.add(
            URI.create("http://localhost"),
            java.net.HttpCookie("SESSION", "planted-by-attacker").apply { path = "/" },
        )
        assertEquals(401, attacker.get("/api/alerts").status)
    }
}
