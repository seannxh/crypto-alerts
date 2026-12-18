package com.sean.cryptoalerts.price

import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import java.math.BigDecimal

/**
 * Looks in the cache first and only asks the real price source for coins it is missing.
 *
 * With several copies of the app, the first one to need a price fetches it and
 * saves it. The others read it from the cache until it expires, so many users
 * and many copies cost one request to CoinGecko, not one each.
 */
class CachingPriceSource(
    private val source: PriceSource,
    private val cache: PriceCache,
    meters: MeterRegistry,
) : PriceSource {

    private val log = LoggerFactory.getLogger(javaClass)

    // These count coins, not requests, and carry no tags. A coin id comes from users, so it must never
    // be a tag (see the cardinality rule in AlertService).
    private val hits = meters.counter("price.cache.hits")
    private val misses = meters.counter("price.cache.misses")

    override fun fetchPrices(coins: Set<String>): Map<String, BigDecimal> {
        val cached = cache.get(coins)
        val missing = coins - cached.keys
        hits.increment(cached.size.toDouble())
        misses.increment(missing.size.toDouble())

        if (missing.isEmpty()) {
            log.debug("Prices for {} came from the cache", coins)
            return cached
        }

        val fresh = source.fetchPrices(missing)
        cache.put(fresh)
        return cached + fresh
    }
}
