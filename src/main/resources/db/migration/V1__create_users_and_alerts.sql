-- The first version of the schema. Never edit this file after it has been released:
-- add a new V2__... file instead, and Flyway will apply only what is new.

CREATE TABLE users (
    id            uuid        PRIMARY KEY,
    email         text        NOT NULL,
    password_hash text        NOT NULL,
    created_at    timestamptz NOT NULL,

    -- Two sign-ups with the same email can never both succeed, even at the same instant.
    CONSTRAINT users_email_key UNIQUE (email)
);

CREATE TABLE alerts (
    id              uuid           PRIMARY KEY,
    -- Deleting a user deletes their alerts, so no orphans are left behind.
    user_id         uuid           NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    coin            text           NOT NULL,
    direction       text           NOT NULL CHECK (direction IN ('ABOVE', 'BELOW')),
    -- numeric, never floating point: money must not pick up rounding errors.
    target_price    numeric(38, 18) NOT NULL CHECK (target_price > 0),
    status          text           NOT NULL CHECK (status IN ('ACTIVE', 'TRIGGERED')),
    created_at      timestamptz    NOT NULL,
    triggered_at    timestamptz,
    triggered_price numeric(38, 18),

    -- An alert has a fired time exactly when it has fired.
    CONSTRAINT alerts_fired_has_time CHECK ((status = 'TRIGGERED') = (triggered_at IS NOT NULL))
);

-- "Show me my alerts, oldest first."
CREATE INDEX alerts_user_created_idx ON alerts (user_id, created_at);

-- The price checker only ever asks for active alerts, so the index holds only those.
CREATE INDEX alerts_active_idx ON alerts (coin) WHERE status = 'ACTIVE';
