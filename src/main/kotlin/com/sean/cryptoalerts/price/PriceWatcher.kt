package com.sean.cryptoalerts.price

import com.sean.cryptoalerts.alert.AlertService
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Every interval: fetch prices for the coins people are watching, then check the alerts.
 *
 * It runs on one thread, and the next run starts only after the last one finishes
 * (fixedDelay), so checks can never overlap.
 */
@Component
@ConditionalOnProperty(name = ["alerts.polling.enabled"], havingValue = "true", matchIfMissing = true)
class PriceWatcher(
    private val alertService: AlertService,
    private val priceSource: PriceSource,
    private val priceCache: PriceCache,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${alerts.polling.interval-ms:60000}")
    fun poll() {
        val coins = alertService.activeCoins()
        if (coins.isEmpty()) return // nothing to watch, so don't call the API

        try {
            val prices = priceSource.fetchPrices(coins)

            // A misspelled coin id never gets a price, so its alert would wait forever. Say so.
            val missing = coins - prices.keys
            if (missing.isNotEmpty()) {
                log.warn("No price found for {}. Check the coin id spelling.", missing)
            }

            priceCache.update(prices)
            alertService.evaluate(prices)
        } catch (e: Exception) {
            // A failed fetch must not kill the schedule. We just try again next time.
            log.warn("Price check failed, will retry: {}", e.message)
        }
    }
}
