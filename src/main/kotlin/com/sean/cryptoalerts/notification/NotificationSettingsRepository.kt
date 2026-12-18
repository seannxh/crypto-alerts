package com.sean.cryptoalerts.notification

import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each user's notification settings are stored.
 *
 * It is an interface so the in-memory version below can be swapped for a
 * database later without changing the rest of the code.
 */
interface NotificationSettingsRepository {
    /** The user's Telegram chat id, or null if they have not set one. */
    fun findTelegramChatId(userId: String): String?

    /** Saves the chat id, or removes it when it is null. */
    fun saveTelegramChatId(userId: String, chatId: String?)
}

/** Keeps settings in memory. They are lost when the app restarts, like the alerts. */
@Repository
class InMemoryNotificationSettingsRepository : NotificationSettingsRepository {

    private val chatIds = ConcurrentHashMap<String, String>()

    override fun findTelegramChatId(userId: String): String? = chatIds[userId]

    override fun saveTelegramChatId(userId: String, chatId: String?) {
        if (chatId == null) chatIds.remove(userId) else chatIds[userId] = chatId
    }
}
