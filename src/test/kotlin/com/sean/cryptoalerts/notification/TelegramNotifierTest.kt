package com.sean.cryptoalerts.notification

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.sean.cryptoalerts.alert.AlertRule
import com.sean.cryptoalerts.alert.AlertStatus
import com.sean.cryptoalerts.alert.Direction
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Talks to a tiny fake Telegram running on this machine. We cannot test against the real one. */
class TelegramNotifierTest {

    private class Call(val path: String, val contentType: String?, val body: String)

    private val token = "123456:SECRET-token-value"
    private val calls = CopyOnWriteArrayList<Call>()
    private var replyStatus = 200
    private var replyDelayMs = 0L

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            calls.add(
                Call(
                    exchange.requestURI.path,
                    exchange.requestHeaders.getFirst("Content-Type"),
                    exchange.requestBody.readBytes().decodeToString(),
                ),
            )
            Thread.sleep(replyDelayMs)
            val bytes = """{"ok":true}""".toByteArray()
            exchange.sendResponseHeaders(replyStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    private val settings = InMemoryNotificationSettingsRepository().apply { saveTelegramChatId("user-1", "123456789") }
    private val baseUrl = "http://127.0.0.1:${server.address.port}"

    // Catches what the notifier logs, so a test can check that the token is not in it.
    private val logs = ListAppender<ILoggingEvent>()
    private val logger = LoggerFactory.getLogger(TelegramNotifier::class.java) as Logger

    @BeforeEach
    fun captureLogs() {
        logs.start()
        logger.addAppender(logs)
    }

    @AfterEach
    fun cleanUp() {
        logger.detachAppender(logs)
        server.stop(0)
    }

    private fun notifier(botToken: String = token, url: String = baseUrl, readTimeoutMs: Long = 2000) =
        TelegramNotifier(settings, url, botToken, readTimeoutMs)

    private fun rule(userId: String = "user-1") = AlertRule(
        id = "rule-1",
        userId = userId,
        coin = "bitcoin",
        direction = Direction.ABOVE,
        targetPrice = BigDecimal("100000"),
        status = AlertStatus.TRIGGERED,
        createdAt = Instant.EPOCH,
        triggeredAt = Instant.EPOCH,
        triggeredPrice = BigDecimal("100500"),
    )

    private fun loggedText(): String =
        logs.list.joinToString("\n") { it.formattedMessage + " " + (it.throwableProxy?.message ?: "") }

    @Test
    fun `posts plain text JSON to the sendMessage path of the bot`() {
        notifier().notify(rule())

        assertEquals(1, calls.size)
        assertEquals("/bot$token/sendMessage", calls[0].path)
        assertTrue(calls[0].contentType!!.startsWith("application/json"))
        assertEquals(
            """{"chat_id":"123456789","text":"bitcoin is above 100000 (now 100500)"}""",
            calls[0].body,
        )
        assertFalse(calls[0].body.contains("parse_mode"))
    }

    @Test
    fun `does nothing when the user has no chat id`() {
        notifier().notify(rule(userId = "someone-else"))

        assertTrue(calls.isEmpty())
    }

    @Test
    fun `does nothing when there is no bot token`() {
        val notifier = notifier(botToken = "")

        notifier.notify(rule())

        assertFalse(notifier.enabled)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `an error response is logged with its status and does not throw`() {
        replyStatus = 403

        notifier().notify(rule())

        assertEquals(1, calls.size)
        assertTrue(loggedText().contains("403"), loggedText())
    }

    @Test
    fun `a slow Telegram times out without throwing`() {
        replyDelayMs = 1500

        notifier(readTimeoutMs = 200).notify(rule())

        assertTrue(loggedText().contains("Could not send"), loggedText())
    }

    @Test
    fun `an unreachable Telegram does not throw`() {
        server.stop(0) // nothing listens on that port any more

        notifier().notify(rule())

        assertTrue(loggedText().contains("Could not send"), loggedText())
    }

    @Test
    fun `the bot token never appears in what is logged`() {
        // Three kinds of failure. The network ones carry the URL, and so the token, in the
        // exception message that the HTTP client builds.
        replyStatus = 500
        notifier().notify(rule())
        replyStatus = 200
        replyDelayMs = 1500
        notifier(readTimeoutMs = 200).notify(rule())
        server.stop(0)
        notifier().notify(rule())

        // Each notifier also logs one startup line. The failures are the warnings.
        val warnings = logs.list.filter { it.level == Level.WARN }
        assertEquals(3, warnings.size)
        warnings.forEach {
            assertNull(it.throwableProxy, "no exception may be attached to a log line")
            assertFalse(it.formattedMessage.contains(token), it.formattedMessage)
            assertFalse(it.formattedMessage.contains("SECRET"), it.formattedMessage)
        }
    }
}

