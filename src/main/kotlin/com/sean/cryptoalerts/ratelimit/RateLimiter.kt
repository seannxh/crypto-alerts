package com.sean.cryptoalerts.ratelimit

/**
 * How one kind of caller is limited: the bucket holds at most [capacity] tokens (the biggest burst),
 * and [refillPerMinute] tokens are added back every minute (the steady rate).
 */
data class BucketSettings(val capacity: Int, val refillPerMinute: Int)

/**
 * The answer to "may this request go ahead?".
 *
 * [remaining] is how many tokens are left, or null when we don't know (Redis was down).
 * [retryAfterSeconds] only matters when [allowed] is false: how long until a token is back.
 */
data class RateLimitDecision(val allowed: Boolean, val remaining: Long?, val retryAfterSeconds: Long)

/** Decides whether a caller may make a request right now. Each request takes one token. */
interface RateLimiter {
    /**
     * Takes one token from the bucket of [id] inside [scope] (for example scope "auth" and an IP address).
     * Different scopes never share tokens, even for the same id.
     */
    fun tryTake(scope: String, id: String, settings: BucketSettings): RateLimitDecision
}
