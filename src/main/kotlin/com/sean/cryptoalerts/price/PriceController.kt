package com.sean.cryptoalerts.price

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal

@RestController
@RequestMapping("/api/prices")
class PriceController(private val priceCache: PriceCache) {

    /** The latest known USD price of each watched coin. Empty until the first check runs. */
    @GetMapping
    fun latest(): Map<String, BigDecimal> = priceCache.all()
}
