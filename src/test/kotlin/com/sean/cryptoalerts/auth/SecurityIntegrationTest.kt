package com.sean.cryptoalerts.auth

import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import java.util.UUID

/**
 * Starts the whole app, with the real security rules, and talks to it over HTTP-style requests.
 * This is the test that proves the pieces fit together: no token means no access,
 * and one user can never reach another user's alerts.
 */
@SpringBootTest(properties = ["alerts.polling.enabled=false"])
class SecurityIntegrationTest {

    @Autowired
    lateinit var context: WebApplicationContext

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    private fun registerAndLogin(): String {
        val email = "${UUID.randomUUID()}@example.com"
        val credentials = """{"email":"$email","password":"correct-horse-battery"}"""

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isCreated)
        val login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isOk)
            .andReturn().response.contentAsString
        return JsonPath.read<String>(login, "$.accessToken")
    }

    private fun createAlert(token: String) =
        mvc.perform(
            post("/api/alerts").header("Authorization", "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}"""),
        )

    @Test
    fun `the health check is open to everyone`() {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk)
    }

    @Test
    fun `alerts need a token`() {
        mvc.perform(get("/api/alerts")).andExpect(status().isUnauthorized)
        mvc.perform(
            post("/api/alerts").contentType(MediaType.APPLICATION_JSON)
                .content("""{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}"""),
        ).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/prices")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `a made-up token is refused`() {
        mvc.perform(get("/api/alerts").header("Authorization", "Bearer not.a.real-token"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `a logged-in user can create and list their alerts`() {
        val token = registerAndLogin()

        createAlert(token).andExpect(status().isCreated)

        mvc.perform(get("/api/alerts").header("Authorization", "Bearer $token"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].coin").value("bitcoin"))
    }

    @Test
    fun `the response never contains a password hash`() {
        val email = "${UUID.randomUUID()}@example.com"

        val body = mvc.perform(
            post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"$email","password":"correct-horse-battery"}"""),
        ).andReturn().response.contentAsString

        assert(!body.contains("passwordHash") && !body.contains("\$2")) { "Response leaked the hash: $body" }
    }

    @Test
    fun `one user cannot see or delete another user's alerts`() {
        val alice = registerAndLogin()
        val bob = registerAndLogin()
        val aliceAlertId = JsonPath.read<String>(createAlert(alice).andReturn().response.contentAsString, "$.id")

        mvc.perform(get("/api/alerts").header("Authorization", "Bearer $bob"))
            .andExpect(jsonPath("$.length()").value(0))
        mvc.perform(delete("/api/alerts/$aliceAlertId").header("Authorization", "Bearer $bob"))
            .andExpect(status().isNotFound)
        mvc.perform(get("/api/alerts").header("Authorization", "Bearer $alice"))
            .andExpect(jsonPath("$.length()").value(1))
    }

    @Test
    fun `wrong password and unknown email both get 401`() {
        val email = "${UUID.randomUUID()}@example.com"
        mvc.perform(
            post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"$email","password":"correct-horse-battery"}"""),
        )

        mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"$email","password":"wrong-password"}"""),
        ).andExpect(status().isUnauthorized)
        mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"nobody-${UUID.randomUUID()}@example.com","password":"wrong-password"}"""),
        ).andExpect(status().isUnauthorized)
    }
}
