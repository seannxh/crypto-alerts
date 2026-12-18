package com.sean.cryptoalerts

/** Settings shared by the tests that start the whole app, so they never need Redis or the real price API. */
object TestProperties {
    // Never call the real price API from a test.
    const val NO_POLLING = "alerts.polling.enabled=false"

    // Keep login sessions in memory, so no Redis is needed.
    const val MEMORY_SESSIONS = "auth.session-store=memory"
    const val NO_REDIS_SESSIONS =
        "spring.autoconfigure.exclude=org.springframework.boot.session.data.redis.autoconfigure.SessionDataRedisAutoConfiguration"

    // Real HTTP tests talk over plain http, and a Secure cookie would not be sent back.
    // Rate limiting talks to Redis, so tests switch it off unless they are about rate limiting.
    const val NO_RATE_LIMIT = "alerts.rate-limit.enabled=false"

    // Real HTTP tests talk over plain http, and a Secure cookie would not be sent back.
    const val INSECURE_COOKIE = "server.servlet.session.cookie.secure=false"
}
