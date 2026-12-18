package com.sean.cryptoalerts.idempotency

import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Keeps idempotency records in Redis, so every copy of the app sees the same keys.
 *
 * Each record is one key such as "idempotency:abc-123" with the value
 * "<fingerprint>|<response>". The response part is empty while the first request
 * is still running.
 *
 * Unlike the price cache, errors are NOT swallowed here. A client that sends an
 * Idempotency-Key is asking for "do this once", and we can't promise that without Redis.
 */
@Component
class RedisIdempotencyStore(
    private val redis: StringRedisTemplate,
    @Value("\${alerts.idempotency.ttl-hours}") ttlHours: Long,
) : IdempotencyStore {

    private val keepFor = Duration.ofHours(ttlHours)

    override fun claim(key: String, fingerprint: String): IdempotencyRecord? {
        repeat(2) {
            // SET ... NX is atomic: if two identical requests arrive at the same moment,
            // exactly one of them wins the key.
            val won = redis.opsForValue().setIfAbsent(redisKey(key), "$fingerprint|", IN_PROGRESS_FOR)
            if (won == true) return null

            // Someone else has it. If it expired between the two calls, the loop tries again.
            redis.opsForValue().get(redisKey(key))?.let { return parse(it) }
        }
        error("Could not claim the idempotency key")
    }

    override fun complete(key: String, fingerprint: String, response: String) {
        redis.opsForValue().set(redisKey(key), "$fingerprint|$response", keepFor)
    }

    override fun release(key: String) {
        redis.delete(redisKey(key))
    }

    private fun parse(value: String): IdempotencyRecord {
        val (fingerprint, response) = value.split("|", limit = 2)
        return IdempotencyRecord(fingerprint, response.ifEmpty { null })
    }

    private fun redisKey(key: String) = "idempotency:$key"

    private companion object {
        // If the app crashes mid-request, the key frees itself after this long.
        val IN_PROGRESS_FOR: Duration = Duration.ofSeconds(60)
    }
}
