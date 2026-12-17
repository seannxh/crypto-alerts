package com.sean.cryptoalerts.alert

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * Tells the user that an alert fired.
 *
 * Only logging exists for now. Email, Discord and text messages can be added
 * later as more implementations of this interface.
 */
fun interface AlertNotifier {
    fun notify(rule: AlertRule)
}

@Component
class LoggingAlertNotifier : AlertNotifier {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun notify(rule: AlertRule) {
        log.info(
            "ALERT {} is {} {} (price is now {})",
            rule.coin,
            rule.direction.name.lowercase(),
            rule.targetPrice.toPlainString(),
            rule.triggeredPrice?.toPlainString(),
        )
    }
}
