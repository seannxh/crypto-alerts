package com.sean.cryptoalerts.auth

import com.nimbusds.jose.jwk.source.ImmutableSecret
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Clock
import javax.crypto.spec.SecretKeySpec

/** Checks the input rules for register and login. Security rules are in SecurityIntegrationTest. */
class AuthControllerTest {

    private val clock = Clock.systemUTC()
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "HmacSHA256")
    private val auth = AuthService(
        InMemoryUserRepository(),
        BCryptPasswordEncoder(),
        TokenService(NimbusJwtEncoder(ImmutableSecret(key)), clock, ttlMinutes = 60),
        clock,
    )
    private val mvc = MockMvcBuilders.standaloneSetup(AuthController(auth)).build()

    private fun register(body: String) =
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))

    @Test
    fun `register returns 201 with the id and email only`() {
        register("""{"email":"sean@example.com","password":"correct-horse-battery"}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.email").value("sean@example.com"))
            .andExpect(jsonPath("$.password").doesNotExist())
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
    }

    @Test
    fun `register rejects an email that is not an address`() {
        register("""{"email":"not-an-email","password":"correct-horse-battery"}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `register rejects a short password`() {
        register("""{"email":"sean@example.com","password":"short"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `register rejects a password longer than BCrypt reads`() {
        register("""{"email":"sean@example.com","password":"${"x".repeat(65)}"}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `register rejects missing fields`() {
        register("""{"email":"sean@example.com"}""").andExpect(status().isBadRequest)
        register("""{"password":"correct-horse-battery"}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `registering twice returns 409`() {
        register("""{"email":"sean@example.com","password":"correct-horse-battery"}""")
        register("""{"email":"sean@example.com","password":"correct-horse-battery"}""")
            .andExpect(status().isConflict)
    }

    @Test
    fun `login rejects absurdly long fields before doing any work`() {
        mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"${"a".repeat(300)}@example.com","password":"correct-horse-battery"}"""),
        ).andExpect(status().isBadRequest)
        mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"sean@example.com","password":"${"p".repeat(10000)}"}"""),
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `login returns a bearer token`() {
        register("""{"email":"sean@example.com","password":"correct-horse-battery"}""")

        mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"sean@example.com","password":"correct-horse-battery"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.accessToken").isNotEmpty)
            .andExpect(jsonPath("$.expiresInSeconds").value(3600))
    }
}
