-- Preserve the existing encrypted two-field delivery material and worker lifecycle.
ALTER TABLE email_outbox DROP CONSTRAINT email_outbox_event_type_check;
ALTER TABLE email_outbox ADD CONSTRAINT email_outbox_event_type_check
    CHECK (event_type IN ('VERIFICATION','RECOVERY','TASK_INVITATION'));
ALTER TABLE task_invitations ADD COLUMN delivery_digest VARCHAR(64)
    CONSTRAINT task_invitation_delivery_digest_check CHECK (delivery_digest ~ '^[0-9a-f]{64}$');
ALTER TABLE task_invitations ADD CONSTRAINT task_invitation_delivery_digest_key UNIQUE(delivery_digest);
-- Old pending invitations are deliberately not mailed during migration.
