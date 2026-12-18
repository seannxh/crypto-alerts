package com.sean.cryptoalerts.auth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.security.Principal

// Fields are nullable so a missing one is reported by validation as a clear 400.
data class RegisterRequest(
    @field:NotNull(message = "email is required")
    @field:Email(message = "email must be a valid address")
    @field:Size(max = 254, message = "email is too long")
    val email: String?,

    // The upper limit is BCrypt's: it only reads the first 72 bytes of a password.
    @field:NotNull(message = "password is required")
    @field:Size(min = 8, max = 64, message = "password must be 8 to 64 characters")
    val password: String?,
)

// The size limits stop an anonymous caller from making us lowercase and hash a huge string.
data class LoginRequest(
    @field:NotNull(message = "email is required")
    @field:Size(max = 254, message = "email is too long")
    val email: String?,

    @field:NotNull(message = "password is required")
    @field:Size(max = 128, message = "password is too long")
    val password: String?,
)

/** What we tell a user about their account. It never includes the password hash. */
data class AccountResponse(val id: String, val email: String)

@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val auth: AuthService,
    private val loginSessions: LoginSessions,
) {

    /**
     * Call this once before the first POST. The response carries the XSRF-TOKEN cookie
     * (see SecurityConfig), whose value the client sends back in the X-XSRF-TOKEN header.
     */
    @GetMapping("/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun csrf() {
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(@Valid @RequestBody request: RegisterRequest): AccountResponse {
        val user = auth.register(request.email!!, request.password!!)
        return AccountResponse(user.id, user.email)
    }

    /** Checks the password, then starts a session. The answer sets the SESSION cookie. */
    @PostMapping("/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        http: HttpServletRequest,
        response: HttpServletResponse,
    ): AccountResponse {
        val user = auth.login(request.email!!, request.password!!)
        loginSessions.start(user, http, response)
        return AccountResponse(user.id, user.email)
    }

    /** Who is logged in right now. A web app calls this on load to find out. */
    @GetMapping("/me")
    fun me(user: Principal): AccountResponse {
        val account = auth.findById(user.name) ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
        return AccountResponse(account.id, account.email)
    }
}
