package com.sean.cryptoalerts.alert

import org.springframework.stereotype.Repository

/**
 * Where alert rules are stored.
 *
 * It is an interface so the in-memory version below can be swapped for a
 * database later without changing the rest of the code.
 */
interface AlertRepository {
    fun save(rule: AlertRule): AlertRule
    fun findAll(): List<AlertRule>
    fun deleteById(id: String): Boolean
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
    override fun deleteById(id: String): Boolean = rules.remove(id) != null
}
