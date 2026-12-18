package com.sean.cryptoalerts.alert

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.Clock
import java.util.UUID

@Service
class AlertService(
    private val repository: AlertRepository,
    private val notifier: AlertNotifier,
    private val clock: Clock,
    private val meters: MeterRegistry,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    init {
        // How many alerts are waiting for their price. It is read from the repository on each scrape,
        // so it is always right. A gauge is the right kind of meter because the number goes up and down.
        Gauge.builder("alerts.active", repository) { it.findActive().size.toDouble() }
            .description("Alerts that have not fired yet")
            .strongReference(true)
            .register(meters)
        // The counter is called alerts.added and not alerts.created on purpose: Prometheus reserves the
        // ending _created, so alerts.created would be shown as plain alerts_total.
        // Counters show up in /actuator/prometheus only after their first use. Creating them now makes
        // them appear with 0 from the start, so a graph or an alert rule never meets a missing series.
        Direction.entries.forEach { count("alerts.added", it); count("alerts.fired", it) }
    }

    fun create(userId: String, coin: String, direction: Direction, targetPrice: BigDecimal): AlertRule {
        // Every active alert adds a coin to the price request. Without a cap, one account could
        // make up thousands of coins and break price checks for everyone.
        if (repository.findByUserId(userId).count { it.status == AlertStatus.ACTIVE } >= MAX_ACTIVE_ALERTS_PER_USER) {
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
            createdAt = clock.instant(),
        )
        repository.save(rule)
        count("alerts.added", direction).increment()
        return rule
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
                    repository.markTriggered(rule.id, price, clock.instant())
                } else {
                    null
                }
            }

        fired.forEach { count("alerts.fired", it.direction).increment() }
        fired.forEach { notifyQuietly(it) }
        return fired
    }

    // CARDINALITY RULE for every metric in this app: a tag may only have a small fixed set of values,
    // such as ABOVE or BELOW. Never tag with a user id, a coin id or anything else a caller can make
    // up, because every new value creates a new time series in Prometheus and they pile up forever.
    private fun count(name: String, direction: Direction) = meters.counter(name, "direction", direction.name)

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
