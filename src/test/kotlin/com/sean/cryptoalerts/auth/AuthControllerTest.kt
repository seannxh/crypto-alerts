package com.sean.cryptoalerts.auth

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.security.Principal
import java.time.Clock
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Checks the input rules and the session behaviour. Security rules are in SecurityIntegrationTest. */
class AuthControllerTest {

    private val auth = AuthService(InMemoryUserRepository(), BCryptPasswordEncoder(), Clock.systemUTC(), SimpleMeterRegistry())
    private val loginSessions = LoginSessions(HttpSessionSecurityContextRepository(), CookieCsrfTokenRepository())
    private val mvc = MockMvcBuilders.standaloneSetup(AuthController(auth, loginSessions)).build()

    private fun register(body: String) =
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))

    private fun login(body: String) =
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))

    private val sean = """{"email":"sean@example.com","password":"correct-horse-battery"}"""

    @Test
    fun `register returns 201 with the id and email only`() {
        register(sean)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.email").value("sean@example.com"))
            .andExpect(jsonPath("$.password").doesNotExist())
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
    }

    @Test
    fun `register rejects an email that is not an address`() {
        register("""{"email":"not-an-email","password":"correct-horse-battery"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `register rejects a short password`() {
        register("""{"email":"sean@example.com","password":"short"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `register rejects a password longer than BCrypt reads`() {
        register("""{"email":"sean@example.com","password":"${"x".repeat(65)}"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `register rejects missing fields`() {
        register("""{"email":"sean@example.com"}""").andExpect(status().isBadRequest)
        register("""{"password":"correct-horse-battery"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `registering twice returns 409`() {
        register(sean)
        register(sean).andExpect(status().isConflict)
    }

    @Test
    fun `login starts a session that remembers the user`() {
        val registered = auth.register("sean@example.com", "correct-horse-battery")

        val result = login(sean)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.email").value("sean@example.com"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
            .andReturn()

        val session = result.request.getSession(false) as MockHttpSession
        assertNotNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY))
        assertNotNull(registered)
    }

    @Test
    fun `a wrong password starts no session`() {
        register(sean)

        val result = login("""{"email":"sean@example.com","password":"nope-nope-nope"}""")
            .andExpect(status().isUnauthorized)
            .andReturn()

        assertNull(result.request.getSession(false))
    }

    @Test
    fun `login rejects absurdly long fields before doing any work`() {
        login("""{"email":"${"a".repeat(300)}@example.com","password":"correct-horse-battery"}""")
            .andExpect(status().isBadRequest)
        login("""{"email":"sean@example.com","password":"${"p".repeat(10000)}"}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `me returns the logged-in account`() {
        val user = auth.register("sean@example.com", "correct-horse-battery")

        mvc.perform(get("/api/auth/me").principal(Principal { user.id }))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(user.id))
            .andExpect(jsonPath("$.email").value("sean@example.com"))
    }

    @Test
    fun `me for an account that no longer exists is a 401`() {
        mvc.perform(get("/api/auth/me").principal(Principal { "deleted-user" }))
            .andExpect(status().isUnauthorized)
    }
}
