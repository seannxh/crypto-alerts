package com.sean.cryptoalerts.coin

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Talks to a tiny fake CoinGecko running on this machine, so no internet is needed. */
class CoinGeckoCoinSourceTest {

    private val requests = CopyOnWriteArrayList<String>()
    private var responseBody = "[]"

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

    private val source = CoinGeckoCoinSource("http://127.0.0.1:${server.address.port}")

    @AfterEach
    fun stopServer() = server.stop(0)

    @Test
    fun `reads the id, symbol and name of each coin, in the order given`() {
        responseBody = """
            [{"id":"bitcoin","symbol":"btc","name":"Bitcoin","current_price":100000,"market_cap":1},
             {"id":"ethereum","symbol":"eth","name":"Ethereum","current_price":2000,"market_cap":2}]
        """

        val coins = source.fetchTop(2)

        assertEquals(listOf(Coin("bitcoin", "BTC", "Bitcoin"), Coin("ethereum", "ETH", "Ethereum")), coins)
    }

    @Test
    fun `asks for the biggest coins by market value in a single request`() {
        source.fetchTop(250)

        assertEquals(1, requests.size)
        assertTrue(requests[0].contains("order=market_cap_desc"))
        assertTrue(requests[0].contains("per_page=250"))
        assertTrue(requests[0].contains("vs_currency=usd"))
    }

    @Test
    fun `skips rows that are missing a field`() {
        responseBody = """[{"id":"bitcoin","symbol":"btc","name":"Bitcoin"},{"id":"broken"},{"symbol":"x","name":"No id"}]"""

        assertEquals(listOf(Coin("bitcoin", "BTC", "Bitcoin")), source.fetchTop(10))
    }
}
