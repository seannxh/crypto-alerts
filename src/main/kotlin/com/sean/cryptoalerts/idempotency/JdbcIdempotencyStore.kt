package com.sean.cryptoalerts.idempotency

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** Keeps idempotency keys in PostgreSQL, in the table made by V2__create_idempotency_keys.sql. */
@Repository
class JdbcIdempotencyStore(
    private val jdbc: JdbcClient,
    private val clock: Clock,
) : IdempotencyStore {

    override fun claim(userId: String, key: String, fingerprint: String): IdempotencyRecord? {
        // If the same key is being claimed by another open transaction, this insert waits until
        // that one commits or rolls back. That is what makes two identical requests safe: they
        // take turns, and the second one sees the first one's answer.
        val won = jdbc.sql(
            """
            INSERT INTO idempotency_keys (user_id, key, fingerprint, created_at)
            VALUES (:userId, :key, :fingerprint, :createdAt)
            ON CONFLICT (user_id, key) DO NOTHING
            """,
        )
            .param("userId", UUID.fromString(userId))
            .param("key", key)
            .param("fingerprint", fingerprint)
            .param("createdAt", clock.instant().atOffset(ZoneOffset.UTC))
            .update() == 1
        if (won) return null

        return jdbc.sql("SELECT fingerprint, response FROM idempotency_keys WHERE user_id = :userId AND key = :key")
            .param("userId", UUID.fromString(userId))
            .param("key", key)
            .query { rs, _ ->
                IdempotencyRecord(
                    fingerprint = rs.getString("fingerprint"),
                    response = requireNotNull(rs.getString("response")) { "A saved idempotency key has no response" },
                )
            }
            .single()
    }

    override fun complete(userId: String, key: String, response: String) {
        val updated = jdbc.sql("UPDATE idempotency_keys SET response = :response WHERE user_id = :userId AND key = :key")
            .param("response", response)
            .param("userId", UUID.fromString(userId))
            .param("key", key)
            .update()
        check(updated == 1) { "Can't complete an idempotency key that was not claimed" }
    }

    override fun deleteCreatedBefore(cutoff: Instant): Int =
        jdbc.sql("DELETE FROM idempotency_keys WHERE created_at < :cutoff")
            .param("cutoff", cutoff.atOffset(ZoneOffset.UTC))
            .update()
}
