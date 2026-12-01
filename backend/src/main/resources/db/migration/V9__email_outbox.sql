-- Separate lifecycle: task/RabbitMQ dispatchers must never claim these rows.
CREATE TABLE email_outbox (
    id uuid PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    event_type varchar(16) NOT NULL CHECK (event_type IN ('VERIFICATION', 'RECOVERY')),
    token_digest varchar(64) NOT NULL CHECK (token_digest ~ '^[0-9a-f]{64}$'),
    encrypted_payload text,
    status varchar(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'DELIVERED', 'DEAD', 'EXPIRED')),
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 10),
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at timestamptz,
    lease_id uuid,
    locked_until timestamptz,
    last_error varchar(32),
    CONSTRAINT email_outbox_identity UNIQUE(event_type, token_digest),
    CONSTRAINT email_outbox_expiry CHECK (expires_at > created_at),
    CONSTRAINT email_outbox_processing CHECK
      ((status = 'PROCESSING' AND lease_id IS NOT NULL AND locked_until IS NOT NULL)
       OR (status <> 'PROCESSING' AND lease_id IS NULL AND locked_until IS NULL)),
    CONSTRAINT email_outbox_payload CHECK
      (status NOT IN ('PENDING','PROCESSING') OR encrypted_payload IS NOT NULL)
);
CREATE INDEX ix_email_outbox_ready ON email_outbox(next_attempt_at, created_at) WHERE status = 'PENDING';
CREATE INDEX ix_email_outbox_lease ON email_outbox(locked_until) WHERE status = 'PROCESSING';
CREATE INDEX ix_email_outbox_expiry ON email_outbox(expires_at) WHERE encrypted_payload IS NOT NULL;
REVOKE ALL ON email_outbox FROM PUBLIC;
-- Migration ownership stays with migrator; deployment provisions roles separately.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'evagita_app') THEN
        REVOKE ALL ON email_outbox FROM evagita_app;
        GRANT SELECT, INSERT, UPDATE ON email_outbox TO evagita_app;
    END IF;
END $$;
