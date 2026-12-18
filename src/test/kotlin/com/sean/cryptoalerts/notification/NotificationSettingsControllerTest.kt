package com.sean.cryptoalerts.notification

import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.security.Principal
import kotlin.test.assertEquals

class NotificationSettingsControllerTest {

    private val user = Principal { "user-1" }
    private val repository = InMemoryNotificationSettingsRepository()

    private fun mvc(botToken: String): MockMvc {
        val telegram = TelegramNotifier(repository, "http://127.0.0.1:1", botToken, 1000)
        return MockMvcBuilders.standaloneSetup(NotificationSettingsController(repository, telegram)).build()
    }

    private fun MockMvc.putSettings(body: String) =
        perform(put("/api/me/notifications").contentType(MediaType.APPLICATION_JSON).content(body).principal(user))

    @Test
    fun `GET starts empty`() {
        mvc("token").perform(get("/api/me/notifications").principal(user))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.telegramChatId").doesNotExist())
            .andExpect(jsonPath("$.telegramEnabled").value(true))
    }

    @Test
    fun `PUT saves the chat id and GET returns it`() {
        val mvc = mvc("token")

        mvc.putSettings("""{"telegramChatId":"123456789"}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.telegramChatId").value("123456789"))

        mvc.perform(get("/api/me/notifications").principal(user))
            .andExpect(jsonPath("$.telegramChatId").value("123456789"))
        assertEquals("123456789", repository.findTelegramChatId("user-1"))
    }

    @Test
    fun `a group chat id with a leading minus is accepted`() {
        mvc("token").putSettings("""{"telegramChatId":"-1001234567890"}""").andExpect(status().isOk)
    }

    @Test
    fun `PUT with null or no chat id clears it`() {
        val mvc = mvc("token")
        repository.saveTelegramChatId("user-1", "123")

        mvc.putSettings("""{"telegramChatId":null}""").andExpect(status().isOk)
        assertEquals(null, repository.findTelegramChatId("user-1"))

        repository.saveTelegramChatId("user-1", "123")
        mvc.putSettings("{}").andExpect(status().isOk)
        assertEquals(null, repository.findTelegramChatId("user-1"))
    }

    @Test
    fun `bad chat ids are rejected with 400 and not saved`() {
        val mvc = mvc("token")
        val bad = listOf("", " ", "abc", "12a45", "12 45", "1-2", "--5", "-", "+123", "1.5", "1234567890123456", "@mychannel")

        for (chatId in bad) {
            mvc.putSettings("""{"telegramChatId":"$chatId"}""").andExpect(status().isBadRequest)
        }
        assertEquals(null, repository.findTelegramChatId("user-1"))
    }

    @Test
    fun `PUT says so when Telegram is switched off, instead of pretending it works`() {
        val mvc = mvc("")

        mvc.putSettings("""{"telegramChatId":"123456789"}""").andExpect(status().isServiceUnavailable)
        assertEquals(null, repository.findTelegramChatId("user-1"))

        mvc.perform(get("/api/me/notifications").principal(user))
            .andExpect(jsonPath("$.telegramEnabled").value(false))
        // Clearing still works with Telegram off.
        mvc.putSettings("{}").andExpect(status().isOk)
    }
}
