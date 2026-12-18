package com.sean.cryptoalerts.coin

import com.sean.cryptoalerts.price.coinGeckoClient
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.ParameterizedTypeReference
import org.springframework.stereotype.Component

/** Reads the biggest coins from CoinGecko's free public API. No API key is needed. */
@Component
class CoinGeckoCoinSource(
    @Value("\${alerts.coingecko.base-url}") baseUrl: String,
) : CoinSource {

    private val client = coinGeckoClient(baseUrl)

    override fun fetchTop(limit: Int): List<Coin> {
        // CoinGecko answers with a list like [{"id":"bitcoin","symbol":"btc","name":"Bitcoin", ...}, ...]
        val response = client.get()
            .uri("/api/v3/coins/markets?vs_currency=usd&order=market_cap_desc&per_page={n}&page=1&sparkline=false", limit)
            .retrieve()
            .body(object : ParameterizedTypeReference<List<Map<String, Any?>>>() {})
            ?: return emptyList()

        return response.mapNotNull { row ->
            val id = row["id"] as? String
            val name = row["name"] as? String
            val symbol = row["symbol"] as? String
            if (id == null || name == null || symbol == null) null else Coin(id, symbol.uppercase(), name)
        }
    }
}
