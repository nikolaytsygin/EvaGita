# Task details: inline editing and participant revocation

The owner can edit status, priority, date and project through the existing versioned `PUT /api/tasks/{id}`. The request retains all other task fields, including resource links. HTTP 409 requires explicit reload; it never silently overwrites another version. Tag fields and relation endpoints are removed by V14. Task responses no longer contain a tags property.

`DELETE /api/task-sharing/tasks/{taskId}/participants/{id}?notify=true|false` returns 204. The optional query parameter defaults to false for compatibility with existing callers; the new confirmation UI defaults its checkbox to true. Only the task owner may revoke. Missing/inaccessible resources remain 404. Only PENDING/ACCEPTED grants transition to REVOKED; repeats are idempotent and do not send another notice or change the initial notification choice.

When requested and the recipient still has the matching verified email, the same database transaction writes an encrypted TASK_REVOKED event. Any enqueue failure rolls back revocation. An unchecked choice creates no revocation event. Existing invitation delivery material is invalidated on revocation. V13 only extends the allowed email event types; V1–V12 and their checksums remain unchanged. The existing email worker validates recipient identity and revoked state, retains retry/lease/expiry behavior, sends a plain-text notice without an access token, and clears delivered ciphertext. SMTP acceptance does not guarantee inbox delivery. A later re-invitation supersedes the old delivery identity.

Participants retain existing status-only rights. Inline property editing, participant email listing and revocation controls are served only through the owner task-details route. No additional authorization, JWT or CSRF exemptions are introduced.

The read-only `RecoveryValidation` utility now validates V1–V13, with unchanged key/baseline/Hibernate checks. Use the matching application artifact for a restored snapshot; the validator never applies migrations itself.

V14 removes only task_tags and tags. Historical V1–V13 SQL stays immutable; all other task/user/project/sharing/email data and optimistic versions are retained. The generic authenticated missing-route response is HTTP 404. The former frontend /tags URL uses the normal unknown-route redirect; no tag page or menu item exists. RecoveryValidation targets the complete V1–V14 schema.
