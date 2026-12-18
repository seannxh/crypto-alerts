package com.sean.cryptoalerts.idempotency

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * Deletes Idempotency-Keys older than `alerts.idempotency.ttl-hours`, so the table doesn't grow forever.
 * It runs once an hour, so a key can live up to an hour longer than that.
 */
@Component
class IdempotencyCleanup(
    private val store: IdempotencyStore,
    private val clock: Clock,
    @Value("\${alerts.idempotency.ttl-hours}") ttlHours: Long,
) {
    private val keepFor = Duration.ofHours(ttlHours)
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    fun removeExpired() {
        try {
            val removed = store.deleteCreatedBefore(clock.instant().minus(keepFor))
            if (removed > 0) log.info("Removed {} expired idempotency keys", removed)
        } catch (e: Exception) {
            // Try again next hour. Nothing depends on this running.
            log.warn("Could not remove expired idempotency keys: {}", e.message)
        }
    }
}
