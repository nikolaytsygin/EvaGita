-- Additive notification type; existing events and ciphertext remain unchanged.
ALTER TABLE email_outbox DROP CONSTRAINT email_outbox_event_type_check;
ALTER TABLE email_outbox ADD CONSTRAINT email_outbox_event_type_check
    CHECK (event_type IN ('VERIFICATION','RECOVERY','TASK_INVITATION','TASK_REVOKED'));
