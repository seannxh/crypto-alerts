package com.sean.cryptoalerts.price

import com.sean.cryptoalerts.alert.AlertService
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal

@RestController
@RequestMapping("/api/prices")
class PriceController(
    private val priceCache: PriceCache,
    private val alertService: AlertService,
) {

    /**
     * The cached price of each coin that has an active alert.
     * It only reads the cache, so calling it never costs a CoinGecko request.
     */
    @GetMapping
    fun latest(): Map<String, BigDecimal> = priceCache.get(alertService.activeCoins())
}
