package com.sean.cryptoalerts.auth

import com.sean.cryptoalerts.UsesDatabase
import com.jayway.jsonpath.JsonPath
import com.sean.cryptoalerts.TestProperties
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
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
import kotlin.test.assertFalse

/**
 * Starts the whole app with the real security rules. This proves the pieces fit together:
 * nobody gets in without logging in, and one user can never reach another user's alerts.
 * Real cookies and real HTTP are covered by RealHttpSessionFlowTest.
 */
@UsesDatabase
@SpringBootTest(
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS, TestProperties.NO_REDIS_SESSIONS,
        TestProperties.NO_RATE_LIMIT,
    ],
)
class SecurityIntegrationTest {

    @Autowired
    lateinit var context: WebApplicationContext

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    private val json = MediaType.APPLICATION_JSON
    private val bitcoinAlert = """{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}"""

    private fun credentials(email: String) = """{"email":"$email","password":"correct-horse-battery"}"""

    /** Registers a new user, logs in, and returns the session that now belongs to them. */
    private fun registerAndLogin(): MockHttpSession {
        val email = "${UUID.randomUUID()}@example.com"
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(json).content(credentials(email)))
            .andExpect(status().isCreated)
        val login = mvc.perform(post("/api/auth/login").with(csrf()).contentType(json).content(credentials(email)))
            .andExpect(status().isOk)
            .andReturn()
        return login.request.getSession(false) as MockHttpSession
    }

    private fun createAlert(session: MockHttpSession) =
        mvc.perform(post("/api/alerts").with(csrf()).session(session).contentType(json).content(bitcoinAlert))

    @Test
    fun `the health check is open to everyone`() {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk)
    }

    @Test
    fun `alerts and prices need a login`() {
        mvc.perform(get("/api/alerts")).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/prices")).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized)
        mvc.perform(post("/api/alerts").with(csrf()).contentType(json).content(bitcoinAlert))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `a request that changes something needs the CSRF token`() {
        mvc.perform(post("/api/auth/register").contentType(json).content(credentials("a@example.com")))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `a logged-in user can create and list their alerts`() {
        val session = registerAndLogin()

        createAlert(session).andExpect(status().isCreated)

        mvc.perform(get("/api/alerts").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].coin").value("bitcoin"))
    }

    @Test
    fun `me tells a logged-in user who they are`() {
        val session = registerAndLogin()

        mvc.perform(get("/api/auth/me").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.email").isNotEmpty)
    }

    @Test
    fun `the response never contains a password hash`() {
        val body = mvc.perform(
            post("/api/auth/register").with(csrf()).contentType(json)
                .content(credentials("${UUID.randomUUID()}@example.com")),
        ).andReturn().response.contentAsString

        assertFalse(body.contains("passwordHash") || body.contains("\$2"), "Response leaked the hash: $body")
    }

    @Test
    fun `one user cannot see or delete another user's alerts`() {
        val alice = registerAndLogin()
        val bob = registerAndLogin()
        val aliceAlertId = JsonPath.read<String>(createAlert(alice).andReturn().response.contentAsString, "$.id")

        mvc.perform(get("/api/alerts").session(bob)).andExpect(jsonPath("$.length()").value(0))
        mvc.perform(delete("/api/alerts/$aliceAlertId").with(csrf()).session(bob)).andExpect(status().isNotFound)
        mvc.perform(get("/api/alerts").session(alice)).andExpect(jsonPath("$.length()").value(1))
    }

    @Test
    fun `logging out ends the session straight away`() {
        val session = registerAndLogin()
        mvc.perform(get("/api/alerts").session(session)).andExpect(status().isOk)

        mvc.perform(post("/api/auth/logout").with(csrf()).session(session)).andExpect(status().isOk)

        mvc.perform(get("/api/alerts").session(session)).andExpect(status().isUnauthorized)
    }

    @Test
    fun `wrong password and unknown email both get 401`() {
        val email = "${UUID.randomUUID()}@example.com"
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(json).content(credentials(email)))

        mvc.perform(
            post("/api/auth/login").with(csrf()).contentType(json)
                .content("""{"email":"$email","password":"wrong-password"}"""),
        ).andExpect(status().isUnauthorized)
        mvc.perform(
            post("/api/auth/login").with(csrf()).contentType(json)
                .content("""{"email":"nobody-${UUID.randomUUID()}@example.com","password":"wrong-password"}"""),
        ).andExpect(status().isUnauthorized)
    }
}
