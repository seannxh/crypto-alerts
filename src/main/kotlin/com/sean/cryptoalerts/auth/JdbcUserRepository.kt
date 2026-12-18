package com.sean.cryptoalerts.auth

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Stores users in PostgreSQL. The table is created by db/migration/V1__create_users_and_alerts.sql. */
@Repository
class JdbcUserRepository(private val jdbc: JdbcClient) : UserRepository {

    /**
     * The database's own unique rule on email decides. If two sign-ups with the same email arrive
     * at the same instant, one insert wins and the other does nothing, so they can't both succeed.
     */
    override fun saveIfAbsent(user: User): Boolean =
        jdbc.sql(
            """
            INSERT INTO users (id, email, password_hash, created_at)
            VALUES (:id, :email, :passwordHash, :createdAt)
            ON CONFLICT (email) DO NOTHING
            """,
        )
            .param("id", UUID.fromString(user.id))
            .param("email", user.email)
            .param("passwordHash", user.passwordHash)
            .param("createdAt", user.createdAt.atOffset(ZoneOffset.UTC))
            .update() == 1

    override fun findByEmail(email: String): User? =
        jdbc.sql("SELECT $COLUMNS FROM users WHERE email = :email")
            .param("email", email)
            .query(toUser)
            .optional()
            .orElse(null)

    override fun findById(id: String): User? {
        // An id that isn't a UUID can't belong to anyone.
        val uuid = try {
            UUID.fromString(id)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return jdbc.sql("SELECT $COLUMNS FROM users WHERE id = :id")
            .param("id", uuid)
            .query(toUser)
            .optional()
            .orElse(null)
    }

    private companion object {
        const val COLUMNS = "id, email, password_hash, created_at"

        val toUser = RowMapper<User> { rs, _ ->
            User(
                id = rs.getString("id"),
                email = rs.getString("email"),
                passwordHash = rs.getString("password_hash"),
                createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
            )
        }
    }
}
