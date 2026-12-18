package com.sean.cryptoalerts.ratelimit

import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered

@Configuration
class RateLimitConfig {

    /**
     * Registered as a servlet filter with the lowest priority, so it runs after Spring Security's
     * filter chain (see RateLimitFilter). Registering it here, and not inside SecurityConfig, means
     * the security setup does not change at all. Switch it off with alerts.rate-limit.enabled=false.
     */
    @Bean
    @ConditionalOnProperty(name = ["alerts.rate-limit.enabled"], havingValue = "true", matchIfMissing = true)
    fun rateLimitFilter(
        limiter: RateLimiter,
        @Value("\${alerts.rate-limit.auth.capacity}") authCapacity: Int,
        @Value("\${alerts.rate-limit.auth.refill-per-minute}") authRefillPerMinute: Int,
        @Value("\${alerts.rate-limit.user.capacity}") userCapacity: Int,
        @Value("\${alerts.rate-limit.user.refill-per-minute}") userRefillPerMinute: Int,
    ): FilterRegistrationBean<RateLimitFilter> {
        val filter = RateLimitFilter(
            limiter,
            BucketSettings(authCapacity, authRefillPerMinute),
            BucketSettings(userCapacity, userRefillPerMinute),
        )
        return FilterRegistrationBean(filter).apply { order = Ordered.LOWEST_PRECEDENCE }
    }
}
