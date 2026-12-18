package com.sean.cryptoalerts.idempotency

/** What we remember about a request that came with an Idempotency-Key. */
data class IdempotencyRecord(
    /** A short summary of the request, used to spot the same key being reused for a different request. */
    val fingerprint: String,
    /** The saved response. It is null while the first request is still being processed. */
    val response: String?,
)

/**
 * Remembers which Idempotency-Keys have been used, so a retried request can be
 * recognised and answered with the original result instead of being done twice.
 */
interface IdempotencyStore {

    /**
     * Tries to claim the key for this request.
     * Returns null when the key was free and now belongs to this request,
     * or the existing record when the key was already used.
     */
    fun claim(key: String, fingerprint: String): IdempotencyRecord?

    /** Saves the response, so later retries with this key get the same answer. */
    fun complete(key: String, fingerprint: String, response: String)

    /** Gives the key back after a failure, so the client can safely retry. */
    fun release(key: String)
}
