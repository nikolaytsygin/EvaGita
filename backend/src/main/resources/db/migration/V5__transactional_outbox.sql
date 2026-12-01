CREATE TABLE outbox_events (
    id uuid NOT NULL,
    event_type varchar(100) NOT NULL,
    aggregate_type varchar(100) NOT NULL,
    aggregate_id varchar(100) NOT NULL,
    payload text NOT NULL,
    status varchar(20) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    created_at timestamp(6) NOT NULL,
    next_attempt_at timestamp(6) NOT NULL,
    published_at timestamp(6),
    last_error text,
    locked_until timestamp(6),
    CONSTRAINT outbox_events_pkey PRIMARY KEY (id),
    CONSTRAINT outbox_events_status_check CHECK (
        ((status)::text = ANY (
            (ARRAY[
                'PENDING'::character varying,
                'PROCESSING'::character varying,
                'PUBLISHED'::character varying,
                'FAILED'::character varying
            ])::text[]
        ))
    )
);

CREATE INDEX ix_outbox_pending ON outbox_events (status, next_attempt_at, created_at);
CREATE INDEX ix_outbox_lease ON outbox_events (status, locked_until);
