package com.sean.cryptoalerts.price

import org.springframework.beans.factory.annotation.Value
import org.springframework.core.ParameterizedTypeReference
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.math.BigDecimal

/**
 * Reads prices from CoinGecko's free public API. No API key is needed.
 * One request fetches every coin we are watching.
 */
@Component
class CoinGeckoPriceSource(
    @Value("\${alerts.coingecko.base-url}") baseUrl: String,
) : PriceSource {

    private val client: RestClient = coinGeckoClient(baseUrl)

    override fun fetchPrices(coins: Set<String>): Map<String, BigDecimal> {
        if (coins.isEmpty()) return emptyMap()

        // CoinGecko answers like {"bitcoin": {"usd": 100500.25}, "ethereum": {"usd": 2000}}
        val response = client.get()
            .uri("/api/v3/simple/price?ids={ids}&vs_currencies=usd", coins.sorted().joinToString(","))
            .retrieve()
            .body(object : ParameterizedTypeReference<Map<String, Map<String, BigDecimal>>>() {})
            ?: return emptyMap()

        return response.mapNotNull { (coin, quotes) -> quotes["usd"]?.let { coin to it } }.toMap()
    }
}
