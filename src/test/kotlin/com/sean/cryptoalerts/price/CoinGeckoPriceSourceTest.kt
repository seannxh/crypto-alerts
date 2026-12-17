package com.sean.cryptoalerts.price

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Talks to a tiny fake CoinGecko running on this machine, so no internet is needed. */
class CoinGeckoPriceSourceTest {

    private val requests = CopyOnWriteArrayList<String>()
    private var responseBody = "{}"

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            requests.add(exchange.requestURI.toString())
            val bytes = responseBody.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    private val source = CoinGeckoPriceSource("http://127.0.0.1:${server.address.port}")

    @AfterEach
    fun stopServer() = server.stop(0)

    @Test
    fun `reads the USD price of each coin`() {
        responseBody = """{"bitcoin":{"usd":100500.25},"ethereum":{"usd":2000}}"""

        val prices = source.fetchPrices(setOf("bitcoin", "ethereum"))

        assertEquals(BigDecimal("100500.25"), prices["bitcoin"])
        assertEquals(0, BigDecimal("2000").compareTo(prices["ethereum"]))
    }

    @Test
    fun `asks for all the coins in a single request`() {
        responseBody = "{}"

        source.fetchPrices(setOf("ethereum", "bitcoin"))

        assertEquals(1, requests.size)
        assertTrue(requests[0].contains("ids=bitcoin,ethereum") || requests[0].contains("ids=bitcoin%2Cethereum"))
        assertTrue(requests[0].contains("vs_currencies=usd"))
    }

    @Test
    fun `leaves out coins the API does not know`() {
        responseBody = """{"bitcoin":{"usd":100500}}"""

        val prices = source.fetchPrices(setOf("bitcoin", "notacoin"))

        assertEquals(setOf("bitcoin"), prices.keys)
    }

    @Test
    fun `makes no request when there are no coins`() {
        assertTrue(source.fetchPrices(emptySet()).isEmpty())
        assertTrue(requests.isEmpty())
    }
}
