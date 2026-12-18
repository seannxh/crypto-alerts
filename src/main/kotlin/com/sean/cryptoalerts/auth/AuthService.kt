package com.sean.cryptoalerts.auth

import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class AuthService(
    private val users: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val clock: Clock,
) {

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
            // The database keeps microseconds, so cut the time to match.
            createdAt = clock.instant().truncatedTo(ChronoUnit.MICROS),
        )
        if (!users.saveIfAbsent(user)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.")
        }
        return user
    }

    /** Returns the user if the email and password are right, and throws 401 if they are not. */
    fun login(email: String, password: String): User {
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
