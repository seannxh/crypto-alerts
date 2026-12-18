package com.sean.cryptoalerts.alert

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Stores alerts in PostgreSQL. The table is created by db/migration/V1__create_users_and_alerts.sql. */
@Repository
class JdbcAlertRepository(private val jdbc: JdbcClient) : AlertRepository {

    override fun add(rule: AlertRule): AlertRule {
        require(rule.status == AlertStatus.ACTIVE) { "Only a new, active alert can be added" }
        jdbc.sql(
            """
            INSERT INTO alerts (id, user_id, coin, direction, target_price, status, created_at)
            VALUES (:id, :userId, :coin, :direction, :targetPrice, 'ACTIVE', :createdAt)
            """,
        )
            .param("id", UUID.fromString(rule.id))
            .param("userId", UUID.fromString(rule.userId))
            .param("coin", rule.coin)
            .param("direction", rule.direction.name)
            .param("targetPrice", rule.targetPrice)
            .param("createdAt", rule.createdAt.atOffset(ZoneOffset.UTC))
            .update()
        return rule
    }

    override fun findByUserId(userId: String): List<AlertRule> {
        val id = userId.asUuid() ?: return emptyList()
        return jdbc.sql("SELECT $COLUMNS FROM alerts WHERE user_id = :userId ORDER BY created_at, id")
            .param("userId", id)
            .query(toAlert)
            .list()
    }

    override fun findActive(): List<AlertRule> =
        jdbc.sql("SELECT $COLUMNS FROM alerts WHERE status = 'ACTIVE' ORDER BY created_at, id")
            .query(toAlert)
            .list()

    override fun countActiveByUserId(userId: String): Int {
        val id = userId.asUuid() ?: return 0
        return jdbc.sql("SELECT count(*) FROM alerts WHERE user_id = :userId AND status = 'ACTIVE'")
            .param("userId", id)
            .query(Int::class.java)
            .single()
    }

    override fun deleteByIdAndUserId(id: String, userId: String): Boolean {
        // An id that isn't a UUID can't exist, so it is simply "not found" and never an error.
        val alertId = id.asUuid() ?: return false
        val owner = userId.asUuid() ?: return false
        return jdbc.sql("DELETE FROM alerts WHERE id = :id AND user_id = :userId")
            .param("id", alertId)
            .param("userId", owner)
            .update() == 1
    }

    /**
     * One statement does the check and the change: the row is updated only while it is still ACTIVE.
     * If two price checks try to fire the same alert at the same moment, the database lets exactly
     * one of them through, and the other gets no row back.
     */
    override fun markTriggered(id: String, price: BigDecimal, at: Instant): AlertRule? {
        val alertId = id.asUuid() ?: return null
        return jdbc.sql(
            """
            UPDATE alerts SET status = 'TRIGGERED', triggered_at = :at, triggered_price = :price
            WHERE id = :id AND status = 'ACTIVE'
            RETURNING $COLUMNS
            """,
        )
            .param("id", alertId)
            .param("at", at.atOffset(ZoneOffset.UTC))
            .param("price", price)
            .query(toAlert)
            .optional()
            .orElse(null)
    }

    private companion object {
        const val COLUMNS =
            "id, user_id, coin, direction, target_price, status, created_at, triggered_at, triggered_price"

        val toAlert = RowMapper<AlertRule> { rs, _ ->
            AlertRule(
                id = rs.getString("id"),
                userId = rs.getString("user_id"),
                coin = rs.getString("coin"),
                direction = Direction.valueOf(rs.getString("direction")),
                targetPrice = rs.getBigDecimal("target_price").tidy(),
                status = AlertStatus.valueOf(rs.getString("status")),
                createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
                triggeredAt = rs.getObject("triggered_at", OffsetDateTime::class.java)?.toInstant(),
                triggeredPrice = rs.getBigDecimal("triggered_price")?.tidy(),
            )
        }

        fun String.asUuid(): UUID? = try {
            UUID.fromString(this)
        } catch (_: IllegalArgumentException) {
            null
        }

        /** The column keeps 18 decimals, so 100000 comes back as 100000.000000000000000000. This drops the padding. */
        fun BigDecimal.tidy(): BigDecimal {
            val stripped = stripTrailingZeros()
            return if (stripped.scale() < 0) stripped.setScale(0) else stripped
        }
    }
}
