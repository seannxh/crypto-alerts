package com.sean.cryptoalerts.auth

import java.time.Instant

/** Someone with an account. The password is never stored, only its BCrypt hash. */
data class User(
    val id: String,
    val email: String,
    val passwordHash: String,
    val createdAt: Instant,
)
