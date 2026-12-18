package com.sean.cryptoalerts.auth

import io.micrometer.core.instrument.MeterRegistry
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.util.UUID

@Service
class AuthService(
    private val users: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val clock: Clock,
    meters: MeterRegistry,
) {

    // The only tag is result, which is success or failure. The email must never be a tag (see the
    // cardinality rule in AlertService). A burst of failures is how password guessing looks.
    private val loginsSucceeded = meters.counter("logins", "result", "success")
    private val loginsFailed = meters.counter("logins", "result", "failure")

    // A real hash of a throwaway password, used when the email is unknown (see login).
    private val unknownUserHash: String = hash("not-a-real-password")

    fun register(email: String, password: String): User {
        if (tooLongForBcrypt(password)) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "password must be at most 72 bytes long.")
        }
        val user = User(
            id = UUID.randomUUID().toString(),
            email = normalise(email),
            passwordHash = hash(password),
            createdAt = clock.instant(),
        )
        if (!users.saveIfAbsent(user)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.")
        }
        return user
    }

    /** Returns the user if the email and password are right, and throws 401 if they are not. */
    fun login(email: String, password: String): User {
        val user = try {
            checkLogin(email, password)
        } catch (e: ResponseStatusException) {
            loginsFailed.increment()
            throw e
        }
        loginsSucceeded.increment()
        return user
    }

    private fun checkLogin(email: String, password: String): User {
        // No registered password can be this long, so don't spend time hashing it.
        if (tooLongForBcrypt(password)) throw wrongLogin()

        val user = users.findByEmail(normalise(email))

        // Check a password hash even when the email is unknown. Otherwise "no such email"
        // would answer faster than "wrong password", and the timing would reveal which emails have accounts.
        val passwordMatches = passwordEncoder.matches(password, user?.passwordHash ?: unknownUserHash)

        // One answer for both cases, so it doesn't say which part was wrong.
        if (user == null || !passwordMatches) throw wrongLogin()
        return user
    }

    // A new exception each time, because an exception object carries its stack trace.
    private fun wrongLogin() = ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password.")

    fun findById(id: String): User? = users.findById(id)

    // BCrypt only reads the first 72 bytes. A character limit isn't enough, because one emoji is 4 bytes.
    private fun tooLongForBcrypt(password: String) = password.toByteArray().size > BCRYPT_MAX_BYTES

    private fun hash(password: String): String =
        requireNotNull(passwordEncoder.encode(password)) { "The password encoder returned no hash" }

    private fun normalise(email: String) = email.trim().lowercase()

    private companion object {
        const val BCRYPT_MAX_BYTES = 72
    }
}
