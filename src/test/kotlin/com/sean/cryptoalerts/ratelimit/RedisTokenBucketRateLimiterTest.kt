package com.sean.cryptoalerts.ratelimit

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Points the limiter at a port where no Redis is running, to prove an outage lets requests through.
 * The Lua script itself needs a real Redis, so it is not tested here.
 */
class RedisTokenBucketRateLimiterTest {

    private val factory = LettuceConnectionFactory(
        RedisStandaloneConfiguration("127.0.0.1", 1),
        LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build(),
    ).apply { afterPropertiesSet() }

    private val limiter = RedisTokenBucketRateLimiter(StringRedisTemplate(factory))

    @AfterEach
    fun close() = factory.destroy()

    @Test
    fun `while Redis is down the request is allowed instead of failing`() {
        val decision = limiter.tryTake("auth", "203.0.113.7", BucketSettings(capacity = 1, refillPerMinute = 1))

        assertTrue(decision.allowed)
        assertNull(decision.remaining)
        assertEquals(0, decision.retryAfterSeconds)
    }

    @Test
    fun `while Redis is down nobody is ever limited, however many requests come`() {
        repeat(5) {
            assertTrue(limiter.tryTake("auth", "203.0.113.7", BucketSettings(capacity = 1, refillPerMinute = 1)).allowed)
        }
    }
}
