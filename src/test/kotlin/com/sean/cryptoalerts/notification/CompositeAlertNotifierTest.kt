package com.sean.cryptoalerts.notification

import com.sean.cryptoalerts.alert.AlertNotifier
import com.sean.cryptoalerts.alert.AlertRule
import com.sean.cryptoalerts.alert.AlertStatus
import com.sean.cryptoalerts.alert.Direction
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.assertEquals

class CompositeAlertNotifierTest {

    private val rule = AlertRule(
        "rule-1", "user-1", "bitcoin", Direction.ABOVE, BigDecimal("100000"), AlertStatus.TRIGGERED, Instant.EPOCH,
    )

    @Test
    fun `calls every notifier`() {
        val seen = mutableListOf<String>()

        CompositeAlertNotifier(listOf(AlertNotifier { seen.add("a") }, AlertNotifier { seen.add("b") })).notify(rule)

        assertEquals(listOf("a", "b"), seen)
    }

    @Test
    fun `a failing notifier does not stop the next one or throw`() {
        val seen = mutableListOf<String>()
        val failing = AlertNotifier { throw IllegalStateException("boom") }

        CompositeAlertNotifier(listOf(failing, AlertNotifier { seen.add("second") })).notify(rule)

        assertEquals(listOf("second"), seen)
    }

    @Test
    fun `a failure in the last notifier does not throw either`() {
        val seen = mutableListOf<String>()

        CompositeAlertNotifier(
            listOf(AlertNotifier { seen.add("first") }, AlertNotifier { throw RuntimeException("boom") }),
        ).notify(rule)

        assertEquals(listOf("first"), seen)
    }
}
