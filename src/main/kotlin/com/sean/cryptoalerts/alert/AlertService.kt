package com.sean.cryptoalerts.alert

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class AlertService(
    private val repository: AlertRepository,
    private val notifier: AlertNotifier,
    private val clock: Clock,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    // The database keeps microseconds, so cut the time to match. That way the alert we return
    // is exactly the alert we stored, down to the last digit.
    private fun now() = clock.instant().truncatedTo(ChronoUnit.MICROS)

    fun create(userId: String, coin: String, direction: Direction, targetPrice: BigDecimal): AlertRule {
        // Every active alert adds a coin to the price request. Without a cap, one account could
        // make up thousands of coins and break price checks for everyone.
        if (repository.countActiveByUserId(userId) >= MAX_ACTIVE_ALERTS_PER_USER) {
            throw ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "You can have at most $MAX_ACTIVE_ALERTS_PER_USER active alerts. Delete one first.",
            )
        }

        val rule = AlertRule(
            id = UUID.randomUUID().toString(),
            userId = userId,
            coin = coin.trim().lowercase(),
            direction = direction,
            targetPrice = targetPrice,
            status = AlertStatus.ACTIVE,
            createdAt = now(),
        )
        return repository.add(rule)
    }

    fun list(userId: String): List<AlertRule> = repository.findByUserId(userId)

    /**
     * Returns true if the user's rule was deleted. It returns false both when there is no such
     * rule and when it belongs to someone else, so nobody can find out which ids exist.
     */
    fun delete(userId: String, id: String): Boolean = repository.deleteByIdAndUserId(id, userId)

    /** The coins we still need prices for. Fired rules don't need watching. */
    fun activeCoins(): Set<String> = repository.findActive().map { it.coin }.toSet()

    /**
     * Checks every active rule against the latest prices.
     * Each rule that is crossed is marked TRIGGERED once, then the user is notified.
     * Returns the rules that fired.
     */
    fun evaluate(prices: Map<String, BigDecimal>): List<AlertRule> {
        val fired = repository.findActive()
            .mapNotNull { rule ->
                val price = prices[rule.coin]
                if (price != null && rule.isCrossedBy(price)) {
                    repository.markTriggered(rule.id, price, now())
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

    companion object {
        const val MAX_ACTIVE_ALERTS_PER_USER = 25
    }
}
