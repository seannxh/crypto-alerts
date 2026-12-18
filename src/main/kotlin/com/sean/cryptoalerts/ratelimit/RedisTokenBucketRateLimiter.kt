package com.sean.cryptoalerts.ratelimit

import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets

/**
 * A token bucket kept in Redis, so every copy of the app shares the same buckets.
 *
 * Each caller has one key such as "ratelimit:auth:203.0.113.7". The whole "read the bucket, add the
 * tokens that came back, take one, write it back" runs as ONE Lua script (ratelimit/token-bucket.lua).
 * Redis runs a script without interruption, so two copies of the app can never read the same count at
 * the same moment and both let a request through. The script also reads the clock of the Redis
 * server, so copies of the app with different clocks still agree.
 *
 * FAIL OPEN: if Redis is down or slow, the request is allowed and we log a warning. Rate limiting is
 * protection, not a feature. The other choice, refusing everyone while Redis is down, would let one
 * broken Redis take the whole API down. The price is that during an outage nothing is limited, so
 * password guessing is possible until Redis is back. Login itself needs Redis for sessions anyway.
 */
@Component
class RedisTokenBucketRateLimiter(private val redis: StringRedisTemplate) : RateLimiter {

    private val log = LoggerFactory.getLogger(javaClass)

    private val script = DefaultRedisScript(
        ClassPathResource("ratelimit/token-bucket.lua").getContentAsString(StandardCharsets.UTF_8),
        List::class.java,
    )

    override fun tryTake(scope: String, id: String, settings: BucketSettings): RateLimitDecision {
        return try {
            val refillPerSecond = settings.refillPerMinute / 60.0
            val result = redis.execute(
                script,
                listOf("ratelimit:$scope:$id"),
                settings.capacity.toString(),
                refillPerSecond.toString(),
            )
            // The script answers [allowed (1 or 0), tokens left, seconds until the next token].
            val (allowed, remaining, retryAfter) = result.map { (it as Number).toLong() }
            RateLimitDecision(allowed == 1L, remaining, retryAfter)
        } catch (e: Exception) {
            log.warn("Rate limiter could not reach Redis, letting the request through: {}", e.message)
            RateLimitDecision(allowed = true, remaining = null, retryAfterSeconds = 0)
        }
    }
}
