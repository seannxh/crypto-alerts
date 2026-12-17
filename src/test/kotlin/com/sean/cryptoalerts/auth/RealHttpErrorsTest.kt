package com.sean.cryptoalerts.auth

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.assertEquals

/**
 * Sends real HTTP requests to a running server. The in-memory MockMvc tests skip the step
 * where Spring forwards errors to "/error", and that step once turned every error for a
 * logged-out caller into a 401. Only a real request shows it.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["alerts.polling.enabled=false"],
)
class RealHttpErrorsTest {

    @Value("\${local.server.port}")
    private var port: Int = 0

    private val client = HttpClient.newHttpClient()

    private fun post(path: String, json: String): Int {
        val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()
    }

    @Test
    fun `registering with a short password gets 400, not 401`() {
        assertEquals(400, post("/api/auth/register", """{"email":"a@example.com","password":"short"}"""))
    }

    @Test
    fun `registering the same email twice gets 409, not 401`() {
        val body = """{"email":"${UUID.randomUUID()}@example.com","password":"correct-horse-battery"}"""

        assertEquals(201, post("/api/auth/register", body))
        assertEquals(409, post("/api/auth/register", body))
    }

    @Test
    fun `a wrong password gets 401 with no token needed to see why`() {
        assertEquals(401, post("/api/auth/login", """{"email":"ghost@example.com","password":"nope-nope-nope"}"""))
    }

    @Test
    fun `a locked endpoint still answers 401 without a token`() {
        val request = HttpRequest.newBuilder(URI.create("http://localhost:$port/api/alerts")).GET().build()

        assertEquals(401, client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode())
    }
}
