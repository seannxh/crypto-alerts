-- One row per Idempotency-Key a user has sent. The row is written in the same transaction as the
-- alert it belongs to, so either both exist or neither does.
CREATE TABLE idempotency_keys (
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    key         text        NOT NULL,
    fingerprint text        NOT NULL,
    -- Filled in before the transaction commits, so a committed row always has it.
    response    text,
    created_at  timestamptz NOT NULL,
    -- The primary key is what makes two identical requests safe: only one insert can win.
    PRIMARY KEY (user_id, key)
);

-- The cleanup job deletes old keys by age.
CREATE INDEX idempotency_keys_created_idx ON idempotency_keys (created_at);
