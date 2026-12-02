# Пункт 4 — SMTP и почтовые приглашения

Дата:2026-12-02. Пользователь разрешил переход к пункту4. **PARTIAL: application LOCAL VERIFIED; actual server SMTP BLOCKED BY INTERACTIVE SUDO / DNS+TLS preparation.** Публикация новых app images и production migrations не выполнялась. К пункту5 не переходили.

## Реализовано локально

- V12 расширяет CHECK email_outbox до TASK_INVITATION, добавляет nullable unique delivery_digest к task_invitations. V1–V11 не менялись. Миграция не рассылает старые приглашения.
- TaskSharingService атомарно сохраняет pending invitation и encrypted email event только для существующего подтверждённого аккаунта. SMTP остаётся вне HTTP/business transaction. Повтор accepted-приглашения не создаёт новое письмо; superseded pending/declined/revoked/expired/current-email mismatch не отправляются.
- Notification nonce —32 случайных байта,43base64url; его SHA256 связывает событие с приглашением. Он аутентифицирует encrypted delivery material, не выдаёт доступ. Существующий формат address+nonce, AES-GCM/AAD UUID, stable external key и mandatory trusted identity guards сохранены. Реальные ключи/credentials не читались и не менялись.
- Worker использует существующие lease fencing,10attempts, bounded exponential backoff+jitter, permanent/transient classification, retention и scrub. Перед SMTP проверяет recipient ID, подтверждённость текущего email, digest, pending state и срок. Отзыв после уже начавшегося SMTP невозможно атомарно отозвать во внешней системе; письмо само не открывает задачу.
- Письмо text/plain UTF8 со стабильным Message-ID и canonical HTTPS /tasks без bearer token. Task title/description/другие приватные поля в письмо не включаются. Принятие возможно только через авторизованный подходящий аккаунт.
- Защита от спама через существующий limiter:20запросов владельца и3на адрес за минутное окно, в том числе для неизвестных адресов. Это memory-local limiter, не распределённая quota. Не меняет одинаковый202 и не раскрывает существование/verification чужого аккаунта.
- Frontend сохраняет существующий VITE_EMAIL_DELIVERY_ENABLED switch и не утверждает inbox delivery. Сообщения учитывают включённость email capability. Production build не обновлялся и остаётся с выключенным email UI/worker.
- Latest schema/runner/restore checks синхронизированы с12; historical V10/V11 tests pinned к своему target. Recovery read-only/key/ACL guards не ослаблены.

## Реальный сервер: только preflight и staging candidate

SSH alias evagita-server-oolonnad, identityoolonnad, hostnamecv8074019.novalocal, Ubuntu26.04.1. Postfix/OpenDKIM не установлены;25/465/587 не слушают. `sudo -n true` → INTERACTIVE_REQUIRED. Не обходили sudo через Docker, не меняли sudoers, не принимали пароль через чат/env/CLI.

DNS over HTTPS с сервера через dns.google: A mail.evagita.ru194.226.112.146; MX10mail.evagita.ru; SPF `v=spf1 ip4:194.226.112.146 a mx ~all`; PTRmail.evagita.ru; DMARCNXDOMAIN. Обычные UDPdig локально дали неполные ответы и не считаются отрицательным подтверждением DNS. Наличие любых прежних DKIM selectors не утверждается. TCP25доGoogle/YandexSMTP получил220, без MAIL/RCPT/DATA. Реальных писем не отправляли, разрешённый личный recipient в публичный отчёт не записан.

Runtime backend network172.31.42.4/gateway172.31.42.1; эти значения — наблюдения, не согласованный новый compose. Действующие release/legacy containers и сервисы не менялись.

## Reviewable административная подготовка

[Процедура и ограничения](../../deploy/mail/README.md), script `deploy/mail/prepare-mail-host.py`. Проверены AST и безопасный отказ без root. Фактическая package installation NOT EXECUTED / NOT VERIFIED. Script не запускает mail units: маскирует только новые mail units, использует временную стандартную package policy для блокировки autostart, останавливается на существующей mail config/policy/ports, upgrade/removal plan, сохраняет private evidence и проверяет app/Nginx baseline. Генерирует DKIM2048 только в защищённом серверном каталоге, выводит исключительно публичный TXT, не перезаписывает существующий ключ. При ошибке не удаляет key/packages/evidence.

Скопирован только candidate в отдельный private staging; checksum совпал, НЕ ИСПОЛНЯЛСЯ:

- Path: `/home/oolonnad/evagita-mail-setup/smtp-stage4-20261202T073352Z/prepare-mail-host.py`
- SHA256: `1020bba535633d3995bd9b6eae86c02a2f9ce196e66dcdc29912017a502f31b5`

После штатного root-выполнения нужны: public DKIM TXT в DNS, DMARC initial observation policy, TLS mail.evagita.ru с hostname verification, конкретные проверенные Postfix/OpenDKIM configs и private-only bind/relay ACL, затем activation и одно согласованное тестовое письмо. Эти шаги ещё не выполнены, поэтому SMTP readiness не объявляется PASS. Не открывать public relay и не делать authentication/TLS bypass.

Send-only MTA не является подтверждением полноценной входящей почты/bounce handling. Postfix spool хранит тексты писем и verification links, поэтому требуется закрытый доступ к spool и private mail logs. App DELIVERED означает SMTP acceptance, а не попадание во входящие. Exactly-once email не гарантируется. На rollback старого app worker должен оставаться выключенным; old application не имеет TASK_INVITATION handler.

## Проверки

- Compile:PASS.
- Targeted `EmailOutboxIntegrationTest,TaskSharingIntegrationTest,FlywayMigrationIntegrationTest`:30 tests,0failures/errors/skipped,BUILD SUCCESS. Новый реальный SMTP fixture проверил invite body/no bearer link,451→retry→250/same event, revoke→EXPIRED/no SMTP, superseded request cancellation и scrub. Первый targeted run имел одну ошибку самого fixture: sender оставался на закрытом temporary receiver; вернули sender на Mailpit перед дальнейшей отправкой, все исходные assertions сохранены.
- Lint/build:PASS, `/var/tmp/eg-smtp-frontend-lint.log`, `/var/tmp/eg-smtp-frontend-build.log`.
- Browser with existing mock harness:84passed,0failed,7viewports; invitations+verification+recovery; `/var/tmp/eg-smtp-browser-final.log`, screenshots under `frontend/test-results/smtp-step4-20261202/`. Это не production browser delivery.
- Full offline Maven `cd backend && ./mvnw -o test`: **447 tests,0failures,0errors,0skipped,BUILD SUCCESS**,6:49min; `/var/tmp/eg-smtp-full-final.log`. Включает fresh/latest schema12, migration runner repeat, historical V10/V11 tests, backup/restore12, crash recovery, security и все прежние tests.
- Python preparation script: syntax/non-root guard PASS, root install NOT EXECUTED. Postfix runtime/config validation NOT VERIFIED; application SMTP negative cases не заменяют проверку этого MTA.
- Production SMTP/DKIM/TLS/inbox: NOT VERIFIED. Production V11/V12 rollout: NOT EXECUTED. Git index/history, keys и рабочие сервисы не менялись.

## Файлы пункта 4

- `backend/src/main/java/com/eva/evagita/service/EmailOutbox.java`
- `backend/src/main/java/com/eva/evagita/service/EmailOutboxWorker.java`
- `backend/src/main/java/com/eva/evagita/service/EmailVerificationMail.java`
- `backend/src/main/java/com/eva/evagita/service/TaskSharingService.java`
- `backend/src/main/java/com/eva/evagita/service/RecoveryValidation.java`
- `backend/src/main/resources/db/migration/V12__task_invitation_email.sql`
- `backend/src/test/java/com/eva/evagita/EmailOutboxIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/FlywayMigrationIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/MigrationRunnerIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/TaskInvitationMigrationTest.java`
- `backend/src/test/java/com/eva/evagita/service/EmailOutboxBackupRestoreIntegrationTest.java`
- `frontend/src/components/TaskParticipants.tsx`
- `frontend/src/pages/TasksPage.tsx`
- `frontend/tests/task-sharing.spec.ts`
- `deploy/mail/prepare-mail-host.py`
- `deploy/mail/README.md`
- `docs/release/task-expansion-step-4-smtp-2026-12-02.md`
- `docs/handbook/00-project-master/CURRENT-STATE.md`
- `docs/handbook/01-architecture/INTEGRATION-ARCHITECTURE.md`

## Итог и сохранность

LOCAL VERIFIED: encrypted queued invitation email, повторные попытки/отмена/scrub, SMTP fixture, frontend states,447backend и84browser checks,lint/build. PARTIAL для всего пункта4: требуется штатный root preparation, public DKIM/DMARC DNS, валидный TLS, review/config validation и activation только новых mail services, затем approved real-recipient test. Root script пока не запускался; masks/policy/key files на сервере им не создавались. Передан только staging candidate.

HEAD `275f6eb6edddbccb10e4517033a571f589ad485b` сохранён; index пуст. Commit/push/deploy не выполнялись. Предыдущий пункт3 и посторонние пользовательские изменения сохранены, кроме намеренных расширений этого пункта. SQL V1–V11 не менялись. Git diff --check PASS. Состояние/общий diff (с прежними изменениями, не приписывается только SMTP): `/var/tmp/eg-smtp-git-final.txt`.


## Продолжение 2026-12-02 — DNS VERIFIED, TLS candidate prepared

Пользователь выполнил подготовку: receipt `/var/backups/evagita-mail-preparation-20261202T074222Z`, публичный DKIM опубликован. Независимый read-only SSH подтвердил postfix3.10.6-4ubuntu2.2,opendkim/opendkim-tools2.11.0~beta2-9.2build1; mail services masked/inactive, SMTP ports не слушают. `sudo -n true` всё ещё требует обычного интерактивного пароля.

Google DoH и Cloudflare DoH подтвердили DKIM selector evagita202612 и одинаковый SHA256 публичного DER key `00bd474d342e89f88134a70ae2063097e94791a224907d1431075a8ae280c172`, DMARC `v=DMARC1; p=none; adkim=s; aspf=s`, mail A194.226.112.146,MX10mail.evagita.ru. Это проверка публичного DNS; private key не читался/не копировался. Root TLS script дополнительно сравнит публичную часть реального server key с этим fingerprint, не печатая key.

Добавлены `deploy/mail/mail-acme.conf` и `prepare-mail-tls.py`. Candidate добавляет только отдельный HTTP80 vhost mail.evagita.ru с ACME challenge и404дляостального. Native nginx-t до/после, graceful reload; source/hash guards, private backups, сравнение original vhost hashes/container IDs/restarts/Nginx master PID, rollback только собственных новых vhost files при ошибке. Existing ACME account выбирается только если он единственный; новый account не регистрируется. Dedicated empty Certbot config и --no-directory-hooks исключают запуск неизвестных global hook-команд. Certificate выдаётся только для mail.evagita.ru; hostname/chain/expiry проверяются OpenSSL. Postfix/OpenDKIM остаются masked, письмо не отправляется. Дополнительный TLS certificate private key остаётся на сервере, AES outbox key/reference не меняются.

Проверки: Python AST и non-root fail-closed guard PASS. Изолированный Nginx1.28 image проверил config syntax, реальное чтение HTTP ACME challenge и404root; external network и host ports отсутствовали, остановлен и удалён только созданный test container. Первая syntax попытка с полностью сброшенными capabilities остановилась на chown temporary cache; повтор с единственным требуемым CHOWN для nginx-t прошёл. В полноценном route test добавлены только CHOWN/SETUID/SETGID для штатного старта его test workers, без host privileges. Это не заменяет native server nginx-t/Certbot: они ещё NOT EXECUTED.

Backend/frontend в этом продолжении не менялись; прежние447backendtests/84browser checks не повторялись. Git diff --check PASS; HEAD/index сохранены. Старые reports описывают состояние до operator preparation; оно superseded этой записью, SMTP activation всё ещё pending.

На установленной Ubuntu default instance — postfix.service, а не postfix@-.service (unit содержит Conflicts с последним). Это необходимо учитывать при будущей activation/renew hook; никаких mail units в этом продолжении не запускали.

TLS candidate staging (НЕ ИСПОЛНЯЛСЯ):

- Directory: `/home/oolonnad/evagita-mail-setup/smtp-tls-20261202T075934Z`
- `prepare-mail-tls.py` SHA256 `065355fd98bddf9e907e874aea546e0f033338393f9a80787d1314d21a9b3567`
- `mail-acme.conf` SHA256 `53400b74f8d3cba4d42e643ff46fae8fca9677103ac4619224ca40a1d7ee25b2`

После operator TLS receipt: подготовить/валидировать точный Postfix/OpenDKIM config и renewal hook для postfix.service, активировать только новые mail units через обычный sudo, проверить private bind/relay rejection/TLS, затем единственное разрешённое SMTP test email. Реальный recipient не публикуется. App images/V11/V12 rollout и worker/capability пока не меняются.


## TLS attempt 20261202T080234Z — failed route probe, controlled retry prepared

Operator выполнил original candidate065355fd…: native nginx-t прошёл, затем exact body check выбросил RuntimeError до вызова Certbot. Собственный mail vhost откатился. Read-only SSH подтвердил отсутствие sites-enabled/available evagita-mail-acme, наличие прежнего webroot/единственного eg-probe, Nginxactive,Postfix/OpenDKIMinactive и работающие release/legacy containers. Mail DNS resolve — только194.226.112.146, AAAAнет уGoogle/Cloudflare. Existing main nginx config включает wildcard sites-enabled/*; точный mail server_name до активации отсутствовал.

Подтверждённый дефект исходной проверки: HTTP выполнялся сразу после asynchronous graceful reload и urllib автоматически следовал canonical redirects. После отката любой неизвестный ACME path с Hostmail отдаёт308наhttps://evagita.ru и затем200HTML SPA — это ожидаемый fallback без mail vhost, не доказательство корректного challenge. Старый скрипт не сохранял per-host HTTP metadata; root-only access logs недоступны непривилегированномуSSH. Поэтому точный ответ первой попытки и причинность reload race пока **NOT VERIFIED**; сама ошибка readiness/diagnostics подтверждена кодом и исправлена. Nginx reload запускает новые worker processes и завершает старые постепенно: [official control documentation](https://nginx.org/en/docs/control.html#reconfiguration).

Изменения только в TLS preparation/tool tests/docs:
- `wait_for_route`: прямойHTTP без redirect follow, exact200/body, bounded15s readiness, повторные соединения с Hostmail; sanitized status/peer/bodyhash/errorclass в private JSONL и последнем исключении. Raw body/headers/URLs с credentials не логируются.
- Строгий resume только известного failed webroot с root-owned baseline receipt и совпадающими текущими app/Nginx fingerprints. Допускаются только известные root-owned directories и прежний32hex diagnostic probe; symlinks/hardlinks/unrelated files отклоняются. Старые artifacts не удаляются.
- Перед retry root script может вывести только статусы/loopback flag записей своего уникального старого probe из access.log, без чужих записей и содержимого логов. Это даст дополнительные доказательства без отдельной privileged log dump.
- Certbot/DNS/key guards/native nginx-t/rollback/mail-inactive policy прежние. Nginx template не менялся. Приложение/backend/frontend не менялись.

`PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s deploy/mail/tests -v`: **5 tests PASS** — old308→newexact200, redirect target с правильным body не считается success и не запрашивается, wrong200HTML fail без логированияbody, resume сохранениеoldprobe/отказ unrelated file, отказsymlink. AST/non-root guard/diff-checkPASS. Прежние backend447/frontend84checks не повторялись, для изменения этого Python helper не требуются. Полный runtime retry/Certbot — NOT EXECUTED.

Original remote candidate/evidence сохранены. Новая staging version (checksum verified; НЕ ВЫПОЛНЯЛАСЬ):

- Directory: `/home/oolonnad/evagita-mail-setup/smtp-tls-retry-20261202T081018Z`
- `prepare-mail-tls.py` SHA256 `1d1213941c79ab7b9331f548fc88d240787507e2bef8485df9a3bd4e5c83895a`
- `mail-acme.conf` SHA256 `53400b74f8d3cba4d42e643ff46fae8fca9677103ac4619224ca40a1d7ee25b2`

Пользователь выполняет обновлённый TLS candidate через обычный interactive sudo, не старую команду. Если снова STOP, sanitized HTTP metadata уже будет в выводе. HEAD275f6eb/index сохранены, commit/push/deploy/SMTPactivation не выполнялись.

## Operator TLS success / private SMTP activation prepared

User supplied successful execution of TLS retry1d121394…: `TLS_PREPARED, MAIL_INACTIVE`, evidence `/var/backups/evagita-mail-tls-20261202T082302Z`, certificate `/etc/letsencrypt/live/mail.evagita.ru/fullchain.pem`. This supersedes the earlier NOT EXECUTED TLS status; successful script includes native certificate chain/hostname/expiry checks. Previous sanitized probe statuses now confirmed:308loopback/200public. Read-only SSH subsequently confirmed Nginxactive,Postfix/OpenDKIMmasked,backendhealthy172.31.42.4/gateway172.31.42.1. No mail sent.

Added guarded first activation `deploy/mail/activate-mail-host.py`, configs in `deploy/mail/config/`, safe readiness/single-message helper `deploy/mail/smtp-probe.py`, tests `deploy/mail/tests/test_activation.py`. See `deploy/mail/README.md` for precise private bind/relay/TLS/sender policy, rollback and limitations. Activation itself sends no DATA and does not change application capabilities/worker/images/DB. Backend network namespace is used only for a native short-lived SMTP diagnostic via nsenter; no app container restart/change.

11 Python tests PASS (6 activation/probe tests+5 prior TLS regression tests). AST and actual non-root activation guard PASS. Native installed Postfix parses staged main/master configurations and reports exactly127.0.0.1:2525 and172.31.42.1:2525 inet listeners; regexp map available. Initial main-only parse warned about missing staged master.cf; complete staged master.cf was then generated from real distributor file and revalidation passed without that warning. This validates syntax, not running services or real DKIM delivery. Root native checks/startup/TLS probes still NOT EXECUTED. Actual SMTP test delivery/inbox/DKIM result NOT VERIFIED.

Staging candidate (NOT EXECUTED):
- `/home/oolonnad/evagita-mail-setup/smtp-activate-20261202T083357Z`
- `SHA256SUMS` SHA256 `dc6310dde7e41083c3fd45e3be2df0580c80bbd17b7e32ba29040b77463a1822`
- All ten manifest entries remotely verified. Extra master.cf is syntax-validation input only; activation independently reads/validates current native master.cf.
- Private recipient JSON resides only in protected local/remote staging, not repository/report.

Next within approved пункт4: operator ordinary interactive sudo activation, inspect receipt, then the single authorized mail probe and recipient authentication/delivery confirmation. No passwords in chat/scripts/environment. Phase5/app publication remains outside this step. No commit/push/index changes; prior447 backend/84 browser checks not rerun because application source unchanged by this infrastructure continuation.

## Private SMTP activation VERIFIED — operator receipt 20261202T083552Z

User executed checked manifestdc6310… via ordinary sudo. Receipt: `UNTRUSTED_RELAY_REJECTED_TLS_VERIFIED`, `BACKEND_NAMESPACE_TLS_AND_SENDER_GUARDS_PASS_NO_DATA`, `SMTP_PRIVATE_ACTIVE_NO_MAIL_SENT`; evidence `/var/backups/evagita-mail-activation-20261202T083552Z`. Native configuration/key validation and service activation succeeded. Subsequent read-only SSH confirmed postfix/opendkim/nginxactive, only127.0.0.1:8891,127.0.0.1:2525,172.31.42.1:2525listeners; existing backendhealthyPID1586801/address172.31.42.4 unchanged.

Postfix check warned about spool/etc/resolv.conf ownership. Read-only stat confirms systemd-resolve:systemd-resolve0644 regular file, not root-owned. No permissions/ownership were changed to suppress it. It did not prevent native startup/private TLS probes. DNS-dependent outgoing delivery remains unverified until the single test; do not conclude success from service activation alone.

Added/staged `deploy/mail/send-approved-test.py`: root-only exact successful-evidence guard, immutable root probe/config hash comparison with operator-checked manifest, current app/Nginx baseline+backend health/network guards, one already authorized recipient via network namespace and durable no-retry ledger. No application deployment/worker enablement. AST/non-root guard/diff-checkPASS; real send NOT EXECUTED. Remote candidate `/home/oolonnad/evagita-mail-setup/smtp-activate-20261202T083357Z/send-approved-test.py`, SHA256 `807c37134d55bb63e7831f11928f3d8d721a8877326923c1f88e8adbd19df837`; companion SHA256SUMS.activation hashdc6310dde7e41083c3fd45e3be2df0580c80bbd17b7e32ba29040b77463a1822. SMTP accepted is distinct from delivery/DKIM/SPF/inbox verification. Commit/push/index unchanged.

## Single approved test email — delivery VERIFIED (2026-12-02)

Operator ran checked send-approved-test.py807c3713… and activation manifestdc6310… via ordinary sudo. Result: `ONE_TEST_EMAIL_SMTP_ACCEPTED`, `APPLICATION_BASELINE_PRESERVED`. User supplied recipient-mailbox screenshot showing subject «Проверка почтовой доставки EvaGita», sender no-reply@evagita.ru and expected generic message/link. This confirms end-to-end delivery of this single authorized test to the recipient mailbox, beyond local queue acceptance. Exact folder/inbox placement is not established by the cropped screenshot. No further test email authorized or sent by this documentation update.

This supersedes prior delivery NOT VERIFIED for this one test. DKIM/SPF/DMARC authentication results remain NOT VERIFIED: screenshot contains no Authentication-Results headers; the lock icon alone is not proof of those checks. Delivery to other providers/addresses and production application email workflows remain NOT VERIFIED. Application SMTP worker/capability and V11/V12 rollout have not been enabled by this step. Postfix spool resolv.conf ownership warning remains documented; the observed test delivery succeeded despite it, no ownership change made.

SMTP infrastructure portion has real TLS/relay/sender checks plus one received message. Next proposed пункт5: reviewed integration/release of participant invitation implementation and application SMTP configuration, preserving private network trust and key guards; requires user's next-step approval. No application deployment/commit/push performed here. Only this report and handbook CURRENT-STATE appended; git diff --check PASS, HEAD/index unchanged.
