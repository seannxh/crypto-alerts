package com.sean.cryptoalerts.alert

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.Clock
import java.util.UUID

@Service
class AlertService(
    private val repository: AlertRepository,
    private val notifier: AlertNotifier,
    private val clock: Clock,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun create(coin: String, direction: Direction, targetPrice: BigDecimal): AlertRule {
        val rule = AlertRule(
            id = UUID.randomUUID().toString(),
            coin = coin.trim().lowercase(),
            direction = direction,
            targetPrice = targetPrice,
            status = AlertStatus.ACTIVE,
            createdAt = clock.instant(),
        )
        return repository.save(rule)
    }

    fun list(): List<AlertRule> = repository.findAll()

    /** Returns true if a rule was deleted, false if there was no rule with that id. */
    fun delete(id: String): Boolean = repository.deleteById(id)

    /** The coins we still need prices for. Fired rules don't need watching. */
    fun activeCoins(): Set<String> =
        repository.findAll().filter { it.status == AlertStatus.ACTIVE }.map { it.coin }.toSet()

    /**
     * Checks every active rule against the latest prices.
     * Each rule that is crossed is marked TRIGGERED once, then the user is notified.
     * Returns the rules that fired.
     */
    fun evaluate(prices: Map<String, BigDecimal>): List<AlertRule> {
        val fired = repository.findAll()
            .filter { it.status == AlertStatus.ACTIVE }
            .mapNotNull { rule ->
                val price = prices[rule.coin]
                if (price != null && rule.isCrossedBy(price)) {
                    repository.markTriggered(rule.id, price, clock.instant())
                } else {
                    null
                }
            }

        fired.forEach { notifyQuietly(it) }
        return fired
    }

    // The rule is already saved as TRIGGERED before we notify, so a failed
    // notification is logged and not retried. That means an alert is never sent
    // twice, but one can be missed. A later PR can make delivery reliable.
    private fun notifyQuietly(rule: AlertRule) {
        try {
            notifier.notify(rule)
        } catch (e: Exception) {
            log.warn("Could not notify about alert {}: {}", rule.id, e.message)
        }
    }
}
