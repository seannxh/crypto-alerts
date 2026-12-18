package com.sean.cryptoalerts.auth

/**
 * A fast fake of the user repository, kept in a plain map, for tests of the services.
 * The real thing is JdbcUserRepository, which has its own tests against a real PostgreSQL.
 */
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
