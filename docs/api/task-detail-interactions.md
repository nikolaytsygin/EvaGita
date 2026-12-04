# Task details: inline editing and participant revocation

The owner can edit status, priority, date and project through the existing versioned `PUT /api/tasks/{id}`. The request retains all other task fields, including resource links. HTTP 409 requires explicit reload; it never silently overwrites another version. Tag fields and relation endpoints are removed by V14. Task responses no longer contain a tags property.

`DELETE /api/task-sharing/tasks/{taskId}/participants/{id}?notify=true|false` returns 204. The optional query parameter defaults to false for compatibility with existing callers; the new confirmation UI defaults its checkbox to true. Only the task owner may revoke. Missing/inaccessible resources remain 404. Only PENDING/ACCEPTED grants transition to REVOKED; repeats are idempotent and do not send another notice or change the initial notification choice.

When requested and the recipient still has the matching verified email, the same database transaction writes an encrypted TASK_REVOKED event. Any enqueue failure rolls back revocation. An unchecked choice creates no revocation event. Existing invitation delivery material is invalidated on revocation. V13 only extends the allowed email event types; V1–V12 and their checksums remain unchanged. The existing email worker validates recipient identity and revoked state, retains retry/lease/expiry behavior, sends a plain-text notice without an access token, and clears delivered ciphertext. SMTP acceptance does not guarantee inbox delivery. A later re-invitation supersedes the old delivery identity.

Participants retain existing status-only rights. Inline property editing, participant email listing and revocation controls are served only through the owner task-details route. No additional authorization, JWT or CSRF exemptions are introduced.

The read-only `RecoveryValidation` utility now validates V1–V13, with unchanged key/baseline/Hibernate checks. Use the matching application artifact for a restored snapshot; the validator never applies migrations itself.

V14 removes only task_tags and tags. Historical V1–V13 SQL stays immutable; all other task/user/project/sharing/email data and optimistic versions are retained. The generic authenticated missing-route response is HTTP 404. The former frontend /tags URL uses the normal unknown-route redirect; no tag page or menu item exists. RecoveryValidation targets the complete V1–V14 schema.

## Inline description and material editing — 4 December 2026

Owner task details expose independent pencil buttons for description, videoConferenceUrl and fileUrl. Each opens an in-place form with explicit Save/Cancel using the existing versioned task PUT; other properties and links are retained. Empty link input sends an empty string (the existing clear contract). Safe material icon/title/domain are one external anchor with target=_blank and rel=noopener noreferrer; its pencil is a separate sibling button. Empty materials provide add actions. No API, schema, sharing or authorization changes.

Property popovers close on pointer interaction or focus outside the current property and on Escape, without writing data. Outside dismissal leaves focus on the intended outside target; Escape/Cancel returns it to the trigger. Content editors do not dismiss on outside clicks/Escape. Only one content editor is active; other property/editor controls are disabled while its draft is open. HTTP409 retains the draft and blocks save until explicit reload; reload preserves the draft and uses the latest task version/other fields. Generic failures preserve draft and allow retry.

## Rich description document — 4 December 2026

V15 adds nullable TEXT tasks.description_document without rewriting description or existing rows. Task request/response add optional nullable string descriptionDocument containing a Tiptap-compatible JSON doc. Existing description remains plain searchable text and is derived server-side when a document is supplied. Supported blocks: paragraphs, h2/h3, lists/checklists, quotes, code blocks, hard breaks/rules; marks: bold/italic/underline/strike/code, safe HTTP/HTTPS links and allowlisted fonts/sizes. JSON is validated in TaskDescription service (200000 characters,100000 plain text characters,depth30,20000nodes); executable HTML, unknown nodes/attributes, userinfo/unsafe protocols and arbitrary CSS are rejected with400. Frontend renders React nodes through an independent allowlist, never stored HTML.

Omitted document on legacy PUT preserves formatting when the plain text is unchanged. Changed plain text without document clears stale formatting. Explicit null clears document; supplied document derives plain text. Version conflict/ownership/sharing rules remain unchanged. Shared task response includes the same optional document; participant status-only mutations preserve it. Historical plain HTML-looking text remains literal, not interpreted. Existing V1–V14 SQL is immutable. RecoveryValidation now targetsV15; actual backup/restore covers legacy13/14 and rich15.

Description pencil opens a centered native modal, max1100px, tall viewport-bounded document area; toolbar/footer remain available while only the document scrolls. Expand is viewport-wide; below600px the dialog is full-screen. Dirty close/Cancel/Escape require confirmation, outside click does not discard, beforeunload warns; focus is trapped/restored.409 preserves draft until explicit reload and save. Fonts:Golos Text/Arial/Georgia; sizes14/16/18/20/24px. Editor is lazy-loaded; general task creation/edit forms can open the same editor without nested HTML forms. Resource link inline editors remain unchanged.

The producer canonicalizes editor JSON before persistence: Tiptap's editor-only link title attribute is omitted from the stored contract. This preserves the strict server attribute allowlist; href/text/target/rel and all supported formatting remain unchanged.

## Task location and material labels — V16

Optional locationUrl is an HTTP/HTTPS resource reference without userinfo, max2048characters, validated with the existing HttpLink contract. V16 adds nullable tasks.location_url (VARCHAR2048) without rewriting old rows. POST/PUT/GET/list/dashboard preview and accepted SharedTask responses include it. PUT omission/null preserves the current reference for older clients; empty string clears. Version/ownership remain unchanged; participant status-only mutations cannot edit location. Resource URLs are never fetched server-side.

Owner card shows three equal rows without a visible group heading: Видеоконференция / Материал / Место. The internal fileUrl/file_url contract is retained for compatibility; only its UI label changes. SVG camera, paperclip-document and map pin share size/stroke/frame. Icon/title/domain form the safe external anchor (noopener noreferrer), pencil is a separate sibling edit button. Place can be added/changed/cleared inline or in creation/general editing forms, is optional and has no built-in map/geolocation permission. Shared task references are read-only; member rights do not expand. Rich description and other links must be retained on all saves. RecoveryValidation targetsV16; real restore compatibility includesV13–V16.

## Форма задачи, календари и единые меню — 4 декабря2026

Форма создания/общего редактирования использует встроенный rich editor,4 равные controls и подготовленные email-приглашения. API остаётся прежним: description + descriptionDocument, date-only dueDate, status/priority/projectId и3URL. Draft participants только локальный список email без account lookup; POST отправляет deduplicated participantEmails не более20, до POST письма не отправляются. Даты выбираются календарём (Сегодня/Без срока), срок в inline карточке сохраняется сразу после выбора; перенос задачи на доске подтверждается существующей кнопкой Перенести. Dropdown statuses/priorities/projects используют общий popover, outside/Escape/keyboard dismissal и reduced-motion. СхемаV16 и права участников не меняются.

## Единая страница задачи — 4 декабря2026

Owner detail следует порядку composer: описание,4metadata controls,3resource cards,полноширинные участники. Due date использует тот же DateInput/native top-layer popover и сохраняется сразу после выбора; disabled при in-flight/content draft. Существующий большой rich editor открывается карандашом, сохраняет plain/document и409/draft protections. Общий modal page lock для editor/task form/revocation сохраняет и восстанавливает body/root styles и scroll position, поддерживает вложенные locks. API, schemaV16, permissions, notify flag и безопасные URL anchors неизменны.

## Компактный roster и resource rail — 4 декабря2026

Три resource links объединены в общую панель, отдельные safe anchors и pencil edits сохранены. Owner participants по-прежнему загружаются целиком тем же GET; на клиенте видны первые6активных PENDING/ACCEPTED, Показать всех/Свернуть меняет только локальное представление без API-записей. Счётчик отражает весь active list; invite/revoke/notify/лимит20/authorization не меняются. Compact email/state/remove rows, invite справа (phonebelow), короткая строка прав. Фокус после удаления отсутствующей строки возвращается к заголовку списка. СхемаV16/backend/outbox неизменны.
