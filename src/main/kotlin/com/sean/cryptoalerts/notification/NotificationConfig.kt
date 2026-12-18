package com.sean.cryptoalerts.notification

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.LoggingAlertNotifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

@Configuration
class NotificationConfig {

    // @Primary makes the composite the AlertNotifier that AlertService receives, so
    // AlertService does not need to change when a new way of notifying is added.
    @Bean
    @Primary
    fun alertNotifier(logging: LoggingAlertNotifier, telegram: TelegramNotifier): AlertNotifier =
        CompositeAlertNotifier(listOf(logging, telegram))
}
