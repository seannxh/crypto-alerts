package com.sean.cryptoalerts.coin

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The list of coins people can choose from. It barely changes, so it is fetched once and kept
 * for an hour. If CoinGecko is down when it needs refreshing, the old list is kept and served,
 * so the coin picker keeps working. It only fails if the list has never been loaded.
 */
@Service
class CoinCatalog(
    private val source: CoinSource,
    private val clock: Clock,
    @Value("\${alerts.coins.count}") private val count: Int,
    @Value("\${alerts.coins.ttl-minutes}") ttlMinutes: Long,
) {

    private val keepFor = Duration.ofMinutes(ttlMinutes)
    private val log = LoggerFactory.getLogger(javaClass)

    private var coins: List<Coin> = emptyList()
    private var loadedAt: Instant? = null

    /** Throws only when there is no list at all, because it has never loaded. */
    @Synchronized
    fun list(): List<Coin> {
        val loaded = loadedAt
        if (loaded != null && clock.instant().isBefore(loaded.plus(keepFor))) return coins

        try {
            val fresh = source.fetchTop(count)
            // An empty answer is more likely a problem than a real empty market, so don't keep it.
            if (fresh.isNotEmpty()) {
                coins = fresh
                loadedAt = clock.instant()
            } else if (loaded == null) {
                error("CoinGecko returned no coins")
            }
        } catch (e: Exception) {
            if (loaded == null) throw e
            log.warn("Could not refresh the coin list, using the old one: {}", e.message)
        }
        return coins
    }
}
