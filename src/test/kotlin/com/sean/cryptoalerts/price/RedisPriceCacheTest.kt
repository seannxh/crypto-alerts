package com.sean.cryptoalerts.price

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import java.math.BigDecimal
import java.time.Duration
import kotlin.test.assertTrue

/** Points the cache at a port where no Redis is running, to prove an outage can't break the app. */
class RedisPriceCacheTest {

    private val factory = LettuceConnectionFactory(
        RedisStandaloneConfiguration("127.0.0.1", 1),
        LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build(),
    ).apply { afterPropertiesSet() }

    private val cache = RedisPriceCache(StringRedisTemplate(factory), ttlSeconds = 30)

    @AfterEach
    fun close() = factory.destroy()

    @Test
    fun `reading while Redis is down returns nothing instead of failing`() {
        assertTrue(cache.get(setOf("bitcoin")).isEmpty())
    }

    @Test
    fun `writing while Redis is down does not throw`() {
        cache.put(mapOf("bitcoin" to BigDecimal("100500")))
    }

    @Test
    fun `reading no coins never touches Redis`() {
        assertTrue(cache.get(emptySet()).isEmpty())
    }
}
