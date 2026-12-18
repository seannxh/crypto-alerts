package com.sean.cryptoalerts.alert

import com.sean.cryptoalerts.idempotency.IdempotencyRecord
import com.sean.cryptoalerts.idempotency.IdempotencyStore
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.security.MessageDigest
import java.util.HexFormat

/**
 * Creates alerts, and makes retries safe when the client sends an Idempotency-Key.
 *
 * It works the way checkout APIs do. A phone on a bad connection sends "create alert",
 * never hears back, and sends it again. With a key, the second request gets the first
 * result back and no duplicate is made.
 *
 *  - Same key, same request: return the saved result.
 *  - Same key, different request: refuse with 422, because it is probably a bug.
 *  - Same key while the first request is still running: refuse with 409.
 *  - No key: create the alert as usual.
 *
 * Keys belong to one user. Two users who pick the same key never see each other's results.
 */
@Service
class AlertCreationService(
    private val alerts: AlertService,
    private val store: IdempotencyStore,
    private val json: JsonMapper,
) {

    /** The alert, and whether it is a saved answer to an earlier request. */
    data class Result(val rule: AlertRule, val replayed: Boolean)

    private val log = LoggerFactory.getLogger(javaClass)

    fun create(
        userId: String,
        idempotencyKey: String?,
        coin: String,
        direction: Direction,
        targetPrice: BigDecimal,
    ): Result {
        if (idempotencyKey == null) {
            return Result(alerts.create(userId, coin, direction, targetPrice), replayed = false)
        }

        if (!VALID_KEY.matches(idempotencyKey)) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Idempotency-Key must be 1 to 100 letters, digits, dashes, dots, colons or underscores.",
            )
        }

        val key = "$userId:$idempotencyKey"
        val fingerprint = fingerprintOf(coin, direction, targetPrice)

        val earlier = try {
            store.claim(key, fingerprint)
        } catch (e: Exception) {
            log.warn("Could not check the idempotency key: {}", e.message)
            throw ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Could not check the Idempotency-Key right now. Try again shortly.",
            )
        }
        if (earlier != null) return replay(earlier, fingerprint)

        return createAndRemember(userId, key, fingerprint, coin, direction, targetPrice)
    }

    private fun replay(earlier: IdempotencyRecord, fingerprint: String): Result {
        if (earlier.fingerprint != fingerprint) {
            throw ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "This Idempotency-Key was already used with a different request.",
            )
        }
        val saved = earlier.response ?: throw ResponseStatusException(
            HttpStatus.CONFLICT,
            "A request with this Idempotency-Key is still being processed. Try again in a moment.",
        )
        return Result(json.readValue(saved, AlertRule::class.java), replayed = true)
    }

    private fun createAndRemember(
        userId: String,
        key: String,
        fingerprint: String,
        coin: String,
        direction: Direction,
        targetPrice: BigDecimal,
    ): Result {
        val rule = try {
            alerts.create(userId, coin, direction, targetPrice)
        } catch (e: Exception) {
            // Nothing was created, so give the key back and let the client retry.
            runCatching { store.release(key) }
            throw e
        }

        // The alert exists now. If saving the answer fails, the client still gets its alert.
        // It only loses protection against a retry of this one request.
        try {
            store.complete(key, fingerprint, json.writeValueAsString(rule))
        } catch (e: Exception) {
            log.warn("Alert {} was created but its idempotency record was not saved: {}", rule.id, e.message)
        }
        return Result(rule, replayed = false)
    }

    companion object {
        private val VALID_KEY = Regex("^[A-Za-z0-9_.:-]{1,100}$")

        /**
         * A short summary of what the request asks for. The coin and price are tidied first,
         * so "Bitcoin" and "bitcoin " count as the same request, and so do 100000 and 100000.00.
         */
        fun fingerprintOf(coin: String, direction: Direction, targetPrice: BigDecimal): String {
            val tidy = "${coin.trim().lowercase()}|$direction|${targetPrice.stripTrailingZeros().toPlainString()}"
            val hash = MessageDigest.getInstance("SHA-256").digest(tidy.toByteArray())
            return HexFormat.of().formatHex(hash)
        }
    }
}
