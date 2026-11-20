# Local UI preview runtime

Only for local visual acceptance. The old `evagita-backend-1` at8081 implements an earlier auth contract (five migrations, no anonymous `/api/auth/csrf`). It must not be used as the backend for the current cookie-auth frontend. An UP healthcheck does not establish API compatibility.

This separate Compose project `evagita-ui-preview-20261120` uses the existing verified RC33 backend image, PostgreSQL17 and RabbitMQ4.3.6 images without pull/build. It owns its own `pgdata`/`mqdata` volumes and bridge172.31.44.0/24. Only backend8081 is published, on host **127.0.0.1:18191**; PostgreSQL/RabbitMQ/management ports are not published. Existing `evagita-*`/`deploy-*` containers and their volumes are not reused or restarted.

The database `evagita_ui_preview` was created empty. FlywayV1–V9 applies at development startup; Hibernate validates. This policy is scoped to this new local DB, not production. Production/legacy accounts and data are not imported. Register a separate local account. A successful real browser registration/login/logout smoke used a synthetic `.invalid` address; no email was sent.

Private runtime configuration and persistent development encryption key/reference are in `~/.config/evagita-ui-preview-20261120/` (directory0700, private files0600). They are generated once for this empty development database, not copied from production. The startup script never generates/replaces them. Preserve the key with this preview database; do not use it as a production key. No secret values are stored in this directory's tracked config, frontend bundle or report.

Start/reuse only this project:

```bash
bash testing/ui-preview/start.sh
cd frontend
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
```

The ignored `frontend/.env.development.local` selects `VITE_API_PROXY_TARGET=http://127.0.0.1:18191` and `VITE_EMAIL_DELIVERY_ENABLED=false`. Vite config loads development env files; explicit process environment retains precedence. These settings do not change production API routing. The fallback remains8081 for other setups; operators must choose a compatible backend. Existing local env settings were retained and backed up privately before adding these two settings.

Cookie Secure=false is restricted to this HTTP localhost preview. HttpOnly/JWT/CSRF remain enabled; no fake tokens, frontend auth bypass, CSRF exemption or backend source change was introduced. SMTP worker is disabled; email verification/recovery delivery is unavailable and identified in the UI.

Readiness includes anonymous GET `/api/auth/csrf`200 and `/api/auth/me`401, then real UI registration201,login200,reload and logout204/cookie deletion. Do not publish CSRF/auth cookie values or passwords when inspecting responses. Health-only or fixture tests are not substitutes for this check.

Bootstrap notes: an initial definitions-only RabbitMQ import failed because vhost `/` did not exist yet. The new preview RabbitMQ was recreated with normal bootstrap, followed by an idempotent policy command. An initial `internal` bridge prevented Docker from publishing the loopback backend port on this host; the new project was moved to its own non-internal bridge. The unused first preview network is retained; no pre-existing resources were removed. This bridge permits outbound connectivity, but no additional host ports are exposed. Do not run cleanup against user projects or delete volumes.
