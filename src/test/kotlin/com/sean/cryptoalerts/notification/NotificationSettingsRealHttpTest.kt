package com.sean.cryptoalerts.notification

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
import kotlin.test.assertTrue

/**
 * Real HTTP with real cookies and CSRF, so we see the real 401 for a logged-out caller and
 * can prove that two users have separate settings. A fake bot token switches Telegram on; the
 * base URL points at a closed port, so nothing here ever reaches the real Telegram.
 */
@UsesDatabase
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS,
        TestProperties.NO_REDIS_SESSIONS, TestProperties.INSECURE_COOKIE, TestProperties.NO_RATE_LIMIT,
        "telegram.bot-token=fake-token-for-tests", "telegram.base-url=http://127.0.0.1:1",
    ],
)
class NotificationSettingsRealHttpTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    private class Reply(val status: Int, val body: String)

    private inner class Browser {
        private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)
        private val client = HttpClient.newBuilder().cookieHandler(cookies).build()

        private fun csrf() = cookies.cookieStore.cookies.firstOrNull { it.name == "XSRF-TOKEN" }?.value

        private fun send(request: HttpRequest.Builder): Reply {
            val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
            return Reply(response.statusCode(), response.body())
        }

        private fun request(path: String) = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))

        fun get(path: String) = send(request(path).GET())

        fun send(method: String, path: String, json: String): Reply {
            val request = request(path)
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(json))
            csrf()?.let { request.header("X-XSRF-TOKEN", it) }
            return send(request)
        }

        fun putSettings(json: String) = send("PUT", "/api/me/notifications", json)
    }

    /** A browser that is registered and logged in as a brand new user. */
    private fun loggedInBrowser(): Browser {
        val browser = Browser()
        assertEquals(204, browser.get("/api/auth/csrf").status)
        val credentials = """{"email":"${UUID.randomUUID()}@example.com","password":"correct-horse-battery"}"""
        assertEquals(201, browser.send("POST", "/api/auth/register", credentials).status)
        assertEquals(200, browser.send("POST", "/api/auth/login", credentials).status)
        return browser
    }

    @Test
    fun `a logged-out caller gets 401 on both endpoints`() {
        val browser = Browser()
        browser.get("/api/auth/csrf")

        assertEquals(401, browser.get("/api/me/notifications").status)
        assertEquals(401, browser.putSettings("""{"telegramChatId":"123"}""").status)
    }

    @Test
    fun `a logged-in user can set, read and clear their chat id`() {
        val browser = loggedInBrowser()

        assertEquals(200, browser.putSettings("""{"telegramChatId":"123456789"}""").status)
        assertTrue(browser.get("/api/me/notifications").body.contains("123456789"))

        assertEquals(200, browser.putSettings("{}").status)
        assertTrue(browser.get("/api/me/notifications").body.contains("\"telegramChatId\":null"))
    }

    @Test
    fun `a bad chat id gets 400`() {
        assertEquals(400, loggedInBrowser().putSettings("""{"telegramChatId":"not-a-number"}""").status)
    }

    @Test
    fun `one user cannot read or change another user's settings`() {
        val alice = loggedInBrowser()
        val bob = loggedInBrowser()

        alice.putSettings("""{"telegramChatId":"111111"}""")

        // Bob sees his own empty settings, not Alice's.
        assertTrue(bob.get("/api/me/notifications").body.contains("\"telegramChatId\":null"))

        // Bob changing his settings leaves Alice's alone.
        assertEquals(200, bob.putSettings("""{"telegramChatId":"222222"}""").status)
        val aliceSees = alice.get("/api/me/notifications").body
        assertTrue(aliceSees.contains("111111") && !aliceSees.contains("222222"), aliceSees)
        assertTrue(bob.get("/api/me/notifications").body.contains("222222"))

        // Bob clearing his setting does not clear Alice's.
        bob.putSettings("{}")
        assertTrue(alice.get("/api/me/notifications").body.contains("111111"))
    }
}
