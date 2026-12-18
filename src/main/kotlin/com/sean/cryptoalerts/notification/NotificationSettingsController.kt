package com.sean.cryptoalerts.notification

import jakarta.validation.Valid
import jakarta.validation.constraints.Pattern
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.security.Principal

/**
 * A null or missing chat id clears the setting. A Telegram chat id is a number, with a leading
 * minus for groups. 15 digits is more than Telegram uses today.
 */
data class NotificationSettingsRequest(
    @field:Pattern(regexp = "^-?[0-9]{1,15}$", message = "telegramChatId must be digits, with an optional leading minus")
    val telegramChatId: String? = null,
)

/** telegramEnabled says whether this server has a bot token, so a user knows if a chat id can work. */
data class NotificationSettingsResponse(
    val telegramChatId: String?,
    val telegramEnabled: Boolean,
)

/** Every endpoint works on the logged-in user's own settings only: there is no user id in the URL. */
@RestController
@RequestMapping("/api/me/notifications")
class NotificationSettingsController(
    private val settings: NotificationSettingsRepository,
    private val telegram: TelegramNotifier,
) {

    @GetMapping
    fun get(user: Principal) = response(user)

    @PutMapping
    fun put(user: Principal, @Valid @RequestBody request: NotificationSettingsRequest): NotificationSettingsResponse {
        // Saying "saved" when nothing can ever be sent would be a lie. Clearing is always allowed.
        if (request.telegramChatId != null && !telegram.enabled) {
            throw ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Telegram notifications are switched off on this server (no bot token is configured).",
            )
        }
        settings.saveTelegramChatId(user.name, request.telegramChatId)
        return response(user)
    }

    private fun response(user: Principal) =
        NotificationSettingsResponse(settings.findTelegramChatId(user.name), telegram.enabled)
}
