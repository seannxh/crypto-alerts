package com.sean.cryptoalerts.auth

import org.springframework.stereotype.Repository

/**
 * Where users are stored. Like the alert repository, it is an interface so a
 * database can replace the in-memory version later.
 */
interface UserRepository {

    /** Saves the user unless the email is already taken. Returns false if it was taken. */
    fun saveIfAbsent(user: User): Boolean

    fun findByEmail(email: String): User?

    fun findById(id: String): User?
}

/** Keeps users in memory, so accounts are lost when the app restarts. */
@Repository
class InMemoryUserRepository : UserRepository {

    private val usersByEmail = HashMap<String, User>()

    // One lock around the check and the save, so two sign-ups with the same email can't both win.
    @Synchronized
    override fun saveIfAbsent(user: User): Boolean {
        if (usersByEmail.containsKey(user.email)) return false
        usersByEmail[user.email] = user
        return true
    }

    @Synchronized
    override fun findByEmail(email: String): User? = usersByEmail[email]

    @Synchronized
    override fun findById(id: String): User? = usersByEmail.values.firstOrNull { it.id == id }
}
