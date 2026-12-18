package com.sean.cryptoalerts.notification

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.AlertRule
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.net.http.HttpClient
import java.time.Duration

/**
 * Sends a fired alert to the owner's phone through the Telegram Bot API.
 *
 * THE BOT TOKEN IS A SECRET. Telegram wants it inside the request URL, so anything that prints
 * the URL (an exception message, a log line) would leak it. That is why this class never logs
 * an exception message and never lets an exception out: it logs only the HTTP status, or a
 * generic sentence.
 *
 * Without a token, Telegram is switched off and notify() does nothing.
 */
@Component
class TelegramNotifier(
    private val settings: NotificationSettingsRepository,
    @Value("\${telegram.base-url}") baseUrl: String,
    // No default token anywhere in the code. It is set only through TELEGRAM_BOT_TOKEN.
    @Value("\${telegram.bot-token:}") private val botToken: String,
    @Value("\${telegram.read-timeout-ms:5000}") readTimeoutMs: Long,
) : AlertNotifier {

    private val log = LoggerFactory.getLogger(javaClass)

    /** False when no bot token is configured. */
    val enabled: Boolean = botToken.isNotBlank()

    // Timeouts matter: without them a slow Telegram would hang the price watcher.
    private val client: RestClient = RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(),
            ).apply { setReadTimeout(Duration.ofMillis(readTimeoutMs)) },
        )
        .build()

    init {
        if (enabled) {
            log.info("Telegram notifications are ON.")
        } else {
            log.info("Telegram notifications are OFF: TELEGRAM_BOT_TOKEN is not set.")
        }
    }

    override fun notify(rule: AlertRule) {
        if (!enabled) return
        val chatId = settings.findTelegramChatId(rule.userId) ?: return

        try {
            // Plain text only (no parse_mode), so nothing in the text can be read as markup.
            client.post()
                .uri("/bot{token}/sendMessage", botToken)
                .body(mapOf("chat_id" to chatId, "text" to messageFor(rule)))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientResponseException) {
            log.warn("Telegram refused the message for alert {}: HTTP {}", rule.id, e.statusCode.value())
        } catch (e: Exception) {
            // Never log e or e.message here: for a network error it contains the URL, and the URL has the token.
            log.warn("Could not send the Telegram message for alert {} ({})", rule.id, e.javaClass.simpleName)
        }
    }

    // Built only from the rule's own fields.
    private fun messageFor(rule: AlertRule): String =
        "${rule.coin} is ${rule.direction.name.lowercase()} ${rule.targetPrice.toPlainString()}" +
            " (now ${rule.triggeredPrice?.toPlainString()})"
}
