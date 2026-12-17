package com.sean.cryptoalerts.price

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
) : PriceSource {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun fetchPrices(coins: Set<String>): Map<String, BigDecimal> {
        val cached = cache.get(coins)
        val missing = coins - cached.keys

        if (missing.isEmpty()) {
            log.debug("Prices for {} came from the cache", coins)
            return cached
        }

        val fresh = source.fetchPrices(missing)
        cache.put(fresh)
        return cached + fresh
    }
}
