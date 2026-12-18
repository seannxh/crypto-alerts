package com.sean.cryptoalerts.alert

import java.math.BigDecimal
import java.time.Instant

/**
 * Where alert rules are stored. The real version is JdbcAlertRepository, which uses PostgreSQL.
 * It is an interface so the services can be tested quickly against a simple in-memory fake.
 */
interface AlertRepository {

    /** Stores a new alert. It must be ACTIVE: an alert only ever becomes TRIGGERED through markTriggered. */
    fun add(rule: AlertRule): AlertRule

    /** One user's alerts, oldest first. */
    fun findByUserId(userId: String): List<AlertRule>

    /** Every user's active alerts. Only the price checker uses this. */
    fun findActive(): List<AlertRule>

    fun countActiveByUserId(userId: String): Int

    /** Deletes the alert only if it belongs to this user. */
    fun deleteByIdAndUserId(id: String, userId: String): Boolean

    /**
     * Marks an ACTIVE rule as TRIGGERED and returns it.
     * Returns null if the rule no longer exists or already fired, so a rule
     * can never fire twice and a deleted rule can never come back.
     */
    fun markTriggered(id: String, price: BigDecimal, at: Instant): AlertRule?
}
