package com.sean.cryptoalerts.coin

import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Clock

class CoinControllerTest {

    private class FakeSource(var failing: Boolean = false) : CoinSource {
        override fun fetchTop(limit: Int): List<Coin> {
            check(!failing) { "CoinGecko is down" }
            return listOf(Coin("bitcoin", "BTC", "Bitcoin"), Coin("ethereum", "ETH", "Ethereum"))
        }
    }

    private fun mvc(source: CoinSource): MockMvc =
        MockMvcBuilders.standaloneSetup(CoinController(CoinCatalog(source, Clock.systemUTC(), 250, 60))).build()

    @Test
    fun `returns the coins as id, symbol and name`() {
        mvc(FakeSource()).perform(get("/api/coins"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].id").value("bitcoin"))
            .andExpect(jsonPath("$[0].symbol").value("BTC"))
            .andExpect(jsonPath("$[0].name").value("Bitcoin"))
            .andExpect(jsonPath("$[1].id").value("ethereum"))
    }

    @Test
    fun `answers 503 when the list cannot be loaded`() {
        mvc(FakeSource(failing = true)).perform(get("/api/coins"))
            .andExpect(status().isServiceUnavailable)
    }
}
