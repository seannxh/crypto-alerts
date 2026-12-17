package com.sean.cryptoalerts

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest

// Polling is switched off so the test never calls the real price API.
@SpringBootTest(properties = ["alerts.polling.enabled=false"])
class CryptoAlertsApplicationTests {

    @Test
    fun `application context starts`() {
    }
}
