CREATE TABLE public.password_recovery_tokens (
    user_id bigint PRIMARY KEY REFERENCES public.users(id) ON DELETE CASCADE,
    digest varchar(64) NOT NULL UNIQUE CONSTRAINT password_recovery_digest_check CHECK (digest ~ '^[0-9a-f]{64}$'),
    target_email varchar(255) NOT NULL,
    token_version bigint NOT NULL,
    created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at timestamp with time zone NOT NULL,
    CONSTRAINT password_recovery_expiry_check CHECK (expires_at > created_at)
);
