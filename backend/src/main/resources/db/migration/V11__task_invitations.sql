CREATE TABLE task_invitations (
    id UUID PRIMARY KEY,
    task_id BIGINT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    email VARCHAR(254) NOT NULL,
    invited_user_id BIGINT REFERENCES users(id) ON DELETE CASCADE,
    state VARCHAR(16) NOT NULL CHECK (state IN ('PENDING','ACCEPTED','DECLINED','REVOKED')),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT task_invitation_email UNIQUE(task_id, email),
    CONSTRAINT task_invitation_expiry CHECK (expires_at > created_at)
);
CREATE INDEX ix_task_invitations_recipient ON task_invitations(invited_user_id, state);
REVOKE ALL ON task_invitations FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname='evagita_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON task_invitations TO evagita_app;
    END IF;
END $$;
