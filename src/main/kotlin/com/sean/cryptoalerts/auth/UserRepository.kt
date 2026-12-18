package com.sean.cryptoalerts.auth

/**
 * Where users are stored. The real version is JdbcUserRepository, which uses PostgreSQL.
 * It is an interface so the services can be tested quickly against a simple in-memory fake.
 */
interface UserRepository {

    /** Saves the user unless the email is already taken. Returns false if it was taken. */
    fun saveIfAbsent(user: User): Boolean

    fun findByEmail(email: String): User?

    fun findById(id: String): User?
}
