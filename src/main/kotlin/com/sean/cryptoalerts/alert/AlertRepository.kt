package com.sean.cryptoalerts.alert

import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant

/**
 * Where alert rules are stored.
 *
 * It is an interface so the in-memory version below can be swapped for a
 * database later without changing the rest of the code.
 */
interface AlertRepository {
    fun save(rule: AlertRule): AlertRule
    fun findAll(): List<AlertRule>
    fun findActive(): List<AlertRule>
    fun deleteById(id: String): Boolean

    /**
     * Marks an ACTIVE rule as TRIGGERED and returns it.
     * Returns null if the rule no longer exists or already fired, so a rule
     * can never fire twice and a deleted rule can never come back.
     */
    fun markTriggered(id: String, price: BigDecimal, at: Instant): AlertRule?
}

/**
 * Keeps rules in memory, in the order they were created.
 * Rules are lost when the app restarts, which is fine until we add a database.
 */
@Repository
class InMemoryAlertRepository : AlertRepository {

    private val rules = LinkedHashMap<String, AlertRule>()

    @Synchronized
    override fun save(rule: AlertRule): AlertRule {
        rules[rule.id] = rule
        return rule
    }

    @Synchronized
    override fun findAll(): List<AlertRule> = rules.values.toList()

    @Synchronized
    override fun findActive(): List<AlertRule> = rules.values.filter { it.status == AlertStatus.ACTIVE }

    @Synchronized
    override fun deleteById(id: String): Boolean = rules.remove(id) != null

    @Synchronized
    override fun markTriggered(id: String, price: BigDecimal, at: Instant): AlertRule? {
        val rule = rules[id] ?: return null
        if (rule.status != AlertStatus.ACTIVE) return null

        val triggered = rule.copy(status = AlertStatus.TRIGGERED, triggeredAt = at, triggeredPrice = price)
        rules[id] = triggered
        return triggered
    }
}
