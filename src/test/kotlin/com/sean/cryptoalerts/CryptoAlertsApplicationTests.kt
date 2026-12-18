package com.sean.cryptoalerts

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest

@UsesDatabase
@SpringBootTest(
    properties = [
        TestProperties.NO_POLLING, TestProperties.MEMORY_SESSIONS, TestProperties.NO_REDIS_SESSIONS,
        TestProperties.NO_RATE_LIMIT,
    ],
)
class CryptoAlertsApplicationTests {

    @Test
    fun `application context starts`() {
    }
}
