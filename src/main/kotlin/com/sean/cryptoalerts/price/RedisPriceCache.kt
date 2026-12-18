package com.sean.cryptoalerts.price

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.Duration

/**
 * Stores each price in Redis as its own key, like "price:bitcoin", with an expiry.
 *
 * The cache is only an optimisation. If Redis is down or slow, a read counts as
 * "not cached" and a write is skipped, so the app carries on by asking CoinGecko.
 */
@Component
class RedisPriceCache(
    private val redis: StringRedisTemplate,
    @Value("\${alerts.price-cache.ttl-seconds}") ttlSeconds: Long,
) : PriceCache {

    private val log = LoggerFactory.getLogger(javaClass)
    private val ttl = Duration.ofSeconds(ttlSeconds)

    override fun get(coins: Set<String>): Map<String, BigDecimal> {
        if (coins.isEmpty()) return emptyMap()

        return try {
            val coinList = coins.toList()
            val values = redis.opsForValue().multiGet(coinList.map(::key)) ?: return emptyMap()
            coinList.zip(values)
                .mapNotNull { (coin, value) -> value?.let { coin to BigDecimal(it) } }
                .toMap()
        } catch (e: Exception) {
            log.warn("Could not read prices from Redis, treating them as not cached: {}", e.message)
            emptyMap()
        }
    }

    override fun put(prices: Map<String, BigDecimal>) {
        try {
            prices.forEach { (coin, price) ->
                redis.opsForValue().set(key(coin), price.toPlainString(), ttl)
            }
        } catch (e: Exception) {
            log.warn("Could not write prices to Redis, skipping the cache: {}", e.message)
        }
    }

    private fun key(coin: String) = "price:$coin"
}
