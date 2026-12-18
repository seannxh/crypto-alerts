package com.sean.cryptoalerts.idempotency

import java.time.Instant

/** An IdempotencyStore kept in a plain map, for tests that don't need a real database. */
class FakeIdempotencyStore : IdempotencyStore {

    private val records = mutableMapOf<String, IdempotencyRecord>()

    override fun claim(userId: String, key: String, fingerprint: String): IdempotencyRecord? {
        records["$userId:$key"]?.let { return it }
        records["$userId:$key"] = IdempotencyRecord(fingerprint, response = "")
        return null
    }

    override fun complete(userId: String, key: String, response: String) {
        val record = records.getValue("$userId:$key")
        records["$userId:$key"] = record.copy(response = response)
    }

    override fun deleteCreatedBefore(cutoff: Instant): Int = 0
}
