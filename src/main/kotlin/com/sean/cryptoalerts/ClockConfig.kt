package com.sean.cryptoalerts

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
class ClockConfig {

    // Injected instead of calling Instant.now() so tests can use a fixed clock.
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
