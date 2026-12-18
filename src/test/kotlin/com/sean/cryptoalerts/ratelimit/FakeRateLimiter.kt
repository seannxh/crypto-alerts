package com.sean.cryptoalerts.ratelimit

/**
 * A rate limiter that lives in memory. It remembers every call, and gives each scope and id its own
 * count of requests (no refill). Set [forced] to make it answer the same thing every time.
 */
class FakeRateLimiter : RateLimiter {

    data class Call(val scope: String, val id: String, val settings: BucketSettings)

    val calls = mutableListOf<Call>()
    var forced: RateLimitDecision? = null
    private val used = mutableMapOf<String, Long>()

    override fun tryTake(scope: String, id: String, settings: BucketSettings): RateLimitDecision {
        calls += Call(scope, id, settings)
        forced?.let { return it }

        val count = (used["$scope:$id"] ?: 0) + 1
        used["$scope:$id"] = count
        return if (count <= settings.capacity) {
            RateLimitDecision(allowed = true, remaining = settings.capacity - count, retryAfterSeconds = 0)
        } else {
            RateLimitDecision(allowed = false, remaining = 0, retryAfterSeconds = 6)
        }
    }

    fun clear() {
        calls.clear()
        used.clear()
        forced = null
    }
}
