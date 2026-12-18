package com.sean.cryptoalerts.idempotency

import java.time.Instant

/** What we remember about a request that came with an Idempotency-Key. */
data class IdempotencyRecord(
    /** A short summary of the request, used to spot the same key being reused for a different request. */
    val fingerprint: String,
    /** The saved response, as JSON. */
    val response: String,
)

/**
 * Remembers which Idempotency-Keys have been used, so a retried request can be
 * recognised and answered with the original result instead of being done twice.
 *
 * Every call must run inside the same database transaction as the work the key protects.
 */
interface IdempotencyStore {

    /**
     * Tries to claim the key for this request.
     * Returns null when the key was free and now belongs to this request, or the saved record
     * when the key was already used. If another request is claiming the same key at this moment,
     * this waits for it to finish, then returns its record, or claims the key if it failed.
     */
    fun claim(userId: String, key: String, fingerprint: String): IdempotencyRecord?

    /** Saves the response, so later retries with this key get the same answer. */
    fun complete(userId: String, key: String, response: String)

    /** Forgets keys created before the cutoff. Returns how many were removed. */
    fun deleteCreatedBefore(cutoff: Instant): Int
}
