package com.sean.cryptoalerts.idempotency

/** An IdempotencyStore kept in a plain map, for tests that don't need a real Redis. */
class FakeIdempotencyStore : IdempotencyStore {

    private val records = mutableMapOf<String, IdempotencyRecord>()

    /** Set to true to behave like a store whose Redis is down. */
    var down = false

    val keys: Set<String> get() = records.keys.toSet()

    override fun claim(key: String, fingerprint: String): IdempotencyRecord? {
        check(!down) { "Redis is down" }
        records[key]?.let { return it }
        records[key] = IdempotencyRecord(fingerprint, response = null)
        return null
    }

    override fun complete(key: String, fingerprint: String, response: String) {
        records[key] = IdempotencyRecord(fingerprint, response)
    }

    override fun release(key: String) {
        records.remove(key)
    }
}
