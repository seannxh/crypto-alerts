package com.sean.cryptoalerts.price

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.AlertService
import com.sean.cryptoalerts.alert.Direction
import com.sean.cryptoalerts.alert.InMemoryAlertRepository
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal
import java.time.Clock

class PriceControllerTest {

    private val cache = FakePriceCache()
    private val alerts = AlertService(InMemoryAlertRepository(), AlertNotifier { }, Clock.systemUTC(), SimpleMeterRegistry())
    private val mvc = MockMvcBuilders.standaloneSetup(PriceController(cache, alerts)).build()

    @Test
    fun `GET returns an empty object when nothing is being watched`() {
        mvc.perform(get("/api/prices"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(0))
    }

    @Test
    fun `GET returns the cached price of each watched coin`() {
        alerts.create("user-1", "bitcoin", Direction.ABOVE, BigDecimal("100000"))
        cache.put(mapOf("bitcoin" to BigDecimal("100500.25"), "ethereum" to BigDecimal("2000")))

        mvc.perform(get("/api/prices"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$.bitcoin").value(100500.25))
    }
}
