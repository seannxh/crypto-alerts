package com.sean.cryptoalerts.coin

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("/api/coins")
class CoinController(private val catalog: CoinCatalog) {

    private val log = LoggerFactory.getLogger(javaClass)

    /** The coins to choose from when making an alert. */
    @GetMapping
    fun list(): List<Coin> = try {
        catalog.list()
    } catch (e: Exception) {
        log.warn("Could not load the coin list: {}", e.message)
        throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The coin list is not available right now.")
    }
}
