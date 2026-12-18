package com.sean.cryptoalerts.alert

import java.math.BigDecimal
import java.time.Instant

/**
 * A fast fake of the alert repository, kept in a plain map, for tests of the services.
 * The real thing is JdbcAlertRepository, which has its own tests against a real PostgreSQL.
 */
class InMemoryAlertRepository : AlertRepository {

    private val rules = LinkedHashMap<String, AlertRule>()

    @Synchronized
    override fun add(rule: AlertRule): AlertRule {
        rules[rule.id] = rule
        return rule
    }

    @Synchronized
    override fun findByUserId(userId: String): List<AlertRule> = rules.values.filter { it.userId == userId }

    @Synchronized
    override fun findActive(): List<AlertRule> = rules.values.filter { it.status == AlertStatus.ACTIVE }

    @Synchronized
    override fun countActiveByUserId(userId: String): Int =
        rules.values.count { it.userId == userId && it.status == AlertStatus.ACTIVE }

    @Synchronized
    override fun deleteByIdAndUserId(id: String, userId: String): Boolean {
        if (rules[id]?.userId != userId) return false
        rules.remove(id)
        return true
    }

    @Synchronized
    override fun markTriggered(id: String, price: BigDecimal, at: Instant): AlertRule? {
        val rule = rules[id] ?: return null
        if (rule.status != AlertStatus.ACTIVE) return null

        val triggered = rule.copy(status = AlertStatus.TRIGGERED, triggeredAt = at, triggeredPrice = price)
        rules[id] = triggered
        return triggered
    }
}
