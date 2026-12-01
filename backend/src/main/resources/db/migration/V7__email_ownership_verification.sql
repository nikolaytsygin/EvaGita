ALTER TABLE public.users
    ADD COLUMN email_verified boolean NOT NULL DEFAULT false,
    ADD COLUMN pending_email varchar(255);

CREATE TABLE public.email_verification_tokens (
    user_id bigint PRIMARY KEY REFERENCES public.users(id) ON DELETE CASCADE,
    digest varchar(64) NOT NULL UNIQUE,
    target_email varchar(255) NOT NULL,
    changes_email boolean NOT NULL,
    expires_at timestamp with time zone NOT NULL
);
