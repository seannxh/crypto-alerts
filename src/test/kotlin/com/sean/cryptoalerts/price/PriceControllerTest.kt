package com.sean.cryptoalerts.price

import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal

class PriceControllerTest {

    private val cache = PriceCache()
    private val mvc = MockMvcBuilders.standaloneSetup(PriceController(cache)).build()

    @Test
    fun `GET returns an empty object before any price is known`() {
        mvc.perform(get("/api/prices"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(0))
    }

    @Test
    fun `GET returns the latest known prices`() {
        cache.update(mapOf("bitcoin" to BigDecimal("100500.25")))

        mvc.perform(get("/api/prices"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.bitcoin").value(100500.25))
    }
}
