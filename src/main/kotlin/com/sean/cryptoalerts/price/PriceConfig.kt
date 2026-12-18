package com.sean.cryptoalerts.price

import io.micrometer.core.instrument.MeterRegistry
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

@Configuration
class PriceConfig {

    // Wraps CoinGecko in the cache. @Primary makes this the PriceSource the rest
    // of the app receives, so nothing else needs to know the cache exists.
    @Bean
    @Primary
    fun cachedPriceSource(coinGecko: CoinGeckoPriceSource, cache: PriceCache, meters: MeterRegistry): PriceSource =
        CachingPriceSource(coinGecko, cache, meters)
}
