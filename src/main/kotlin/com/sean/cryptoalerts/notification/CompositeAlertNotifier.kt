package com.sean.cryptoalerts.notification

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.AlertRule
import org.slf4j.LoggerFactory

/**
 * Sends one alert through every notifier it is given.
 *
 * Each notifier gets its own try/catch, so a failing one never stops the others.
 * We log only the exception type and not its message: a message from an HTTP client can
 * contain the request URL, and the Telegram URL contains the bot token.
 */
class CompositeAlertNotifier(private val notifiers: List<AlertNotifier>) : AlertNotifier {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun notify(rule: AlertRule) {
        for (notifier in notifiers) {
            try {
                notifier.notify(rule)
            } catch (e: Exception) {
                log.warn(
                    "{} failed for alert {} ({})",
                    notifier.javaClass.simpleName, rule.id, e.javaClass.simpleName,
                )
            }
        }
    }
}
