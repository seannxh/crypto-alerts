package com.sean.cryptoalerts.auth

import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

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

/** What we tell a new user about their account. It never includes the password hash. */
data class RegisteredUser(val id: String, val email: String)

data class LoginResponse(val accessToken: String, val tokenType: String, val expiresInSeconds: Long)

@RestController
@RequestMapping("/api/auth")
class AuthController(private val auth: AuthService) {

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(@Valid @RequestBody request: RegisterRequest): RegisteredUser {
        val user = auth.register(request.email!!, request.password!!)
        return RegisteredUser(user.id, user.email)
    }

    @PostMapping("/login")
    fun login(@Valid @RequestBody request: LoginRequest): LoginResponse {
        val token = auth.login(request.email!!, request.password!!)
        return LoginResponse(token.value, "Bearer", token.expiresInSeconds)
    }
}
