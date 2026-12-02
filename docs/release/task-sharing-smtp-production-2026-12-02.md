# Публикация участников задач и SMTP — 2026-12-02

**PUBLISHED / VERIFIED в указанном ниже объёме**, https://evagita.ru. Пользователь разрешил следующий этап интеграции и публикации после получения единственного тестового письма. Новые commits/push не выполнялись: опубликован зафиксированный dirty source snapshot, а не утверждение, что вся реализация присутствует в HEAD.

## Source и сохранность

Base HEAD `275f6eb6edddbccb10e4517033a571f589ad485b`, branch feat/dashboard-redesign. Source fingerprint `8a14b7bf2eeb28b3a3a9bd86cb9ee1a08b0a369f798a01bb842229bb63f3df77`: canonical sorted path→SHA256 JSON (backend main/resources, Maven inputs, frontend source/public/build inputs и migration runner). Source inventory и source-snapshot.tar.gz сохранены в evidence. Docker revision label указывает base HEAD; source.rc=dirty-snapshot и fingerprint различают реальные опубликованные байты. Это локальная provenance, не signed registry attestation и не новый Git commit.

Перед публикацией сохранены status, HEAD, staged/unstaged binary patch и SHA256 inventory2874неигнорируемых пользовательских файлов. После сборки и публикации все2874 совпали побайтно, отсутствующих0; HEAD/index совпали. Затем намеренно добавлен этот отчёт и актуализированы два handbook-документа. Посторонние Jenkins/Compose/Kubernetes/Dockerfile изменения не включались в application payload и не исправлялись. Private UX, credentials, recipient fixture и private keys в source snapshot не входят.

## Проверки и build

- Предшествующий полный Maven run этой реализации:447tests,0failures/errors/skipped,BUILD SUCCESS (`/var/tmp/eg-smtp-full-final.log`); XML totals повторно сверены. Source application в данном продолжении не менялся; полный suite заново не запускался.
- Предшествующие84browser fixture checks и targeted30backendtests PASS сохранены в отчёте пункта4; они не выданы за новую live проверку.
- В этом продолжении `backend/./mvnw -o -DskipTests package`: PASS. Это packaging, не дополнительный запуск tests.
- Frontend `npm run lint`: PASS; `VITE_EMAIL_DELIVERY_ENABLED=true npm run build`: PASS. Публичный CAPTCHA client key совпал с прежним dist, значение не выводилось.
- Native server Compose candidate `config -q`: PASS.
- `git diff --check`: PASS.

Новые Linux/amd64 images собраны на сервере --network=none/--pull=false поверх exact existing release images, без обновления JRE/Nginx/Flyway:

| Role | Tag | Docker image ID |
|---|---|---|
| Backend | evagita-backend:sharing-smtp-8a14b7bf2eeb | sha256:8b5fcfc66d87182133fd3e3299dcb3af5ced2d355796b4c696bdc8434958d9a1 |
| Frontend | evagita-frontend:sharing-smtp-8a14b7bf2eeb | sha256:cc7c8fe2e11d7118a6c69140d4987a8cdc91213a20712a233a7465863a3418fe |
| Migration | evagita-migration-runner:sharing-smtp-8a14b7bf2eeb | sha256:206e9178d80f2c30349e28256889b75feaa9659f4991d174e2383eb4ecfd9a8e |

IDs не являются registry OCI manifest digests. Source/payload SHA256 и exact base image IDs находятся в release.json; generic frontend Dockerfile из dirty worktree не применялся к production.

## Исполнение / данные / rollback

Server identityoolonnad/cv8074019.novalocal, Dockerdefault/noDOCKER_HOST подтверждены. До операций около3868MiB MemAvailable/51GiB свободно. Окно: start2026-12-02T08:43:39.213194Z, deadline09:13:39.213194Z; rollout завершён08:44:28.890754Z (11:44:28МСК). Memory gates/30min deadline сохранены.

Старый migration image validateV1–V10 PASS. Остановлен только release backend; инфраструктура и Nginx оставались running. Backup после прекращения app writes: `BACKUP_PASS /home/oolonnad/evagita-releases/first-20261120/backups/20261202T084341649085Z`. Existing backup.py проверил dump/list/checksums/completion. Production restore не выполнялся.

Новый migration image применил V11/V12. История12successfulrows, первые10/checksums без изменений. Повторныйmigrate no-op; полныйvalidatePASS. Aggregate row hashes/counts всех существовавших app tables до и после миграций совпали; появилась только пустаяtask_invitations. Никакие row contents не выводились. Старые SQL V1–V10 не изменены.

Release compose.json изменён только для3image references и backend SMTP/network config: static releaseIPv4=172.31.42.4, extra_hosts mail.evagita.ru→172.31.42.1, SMTP2525/authfalse/STARTTLSenable+required, no-reply sender/publicHTTPSURL, EMAIL_OUTBOX_WORKER_ENABLED=true. До включения подтверждён нулевой неистёкший pending/processing backlog. TLS hostname verification в application.properties=true сохранена. Secret files/AES key/trusted reference/JWT/cookies не менялись. Новый frontend build включает email capability.

Подняты только releasebackend/frontend --no-deps/--pull never. Backendhealthy,OOMfalse,restarts0, staticIP. Management health на отдельном внутреннем9091 /actuator/health=UP. Ранние ручные запросы на8081 actuator пути были ошибочными (не management port), не считаются health evidence. В проверенных250startup/loglines нет email_outbox poll_failed/retention_blocked. Это не доказательство реальной отправки каждой категории писем из приложения.

Все прежние unrelated containers (ID/image/status/restarts/OOM), networks/volumes и прежние tag mappings сохранены. HostNginx/Postfix/OpenDKIM/DNS/TLS не менялись. Старые app/migration images, compose.before.json и backup сохранены. Автоматический rollback не понадобился. Guarded rollback возвращает прежние app images/SMTPdisabled config, сохраняет применённыеV11/V12 и полный migration image; автоматический restore/drop/down migration запрещён. При rollback после фактического использования нового функционала отдельно оценивать изменение доступа/данных, не удалять их.

## Реальный public browser

16PASS, pageErrors0. Normal login существующим synthetic account, без mocks/JWT injection/TLS bypass. Проверены:

- www→canonicalHTTPS,Secure/HttpOnly/SameSiteLax auth-cookie, reload session;
- shared section «Со мной поделились» и owner participants UI;
- реальные GET invitations/sharedtasks/ownerparticipants →200/arrays;
- новая форма с email участников, create201, resourceURLs и кликабельные text links;
- редактирование, реальный409с сохранением draft и подтверждением загрузкиserverversion;
- detail/modal1440×900,1024×900,390×844, horizontaloverflow0, modalgeometry;
- calendar exact-date routing, отсутствие списка подcalendar;
- logout204/cookieremoved/me401;
- recovery UI теперь enabled; submit не нажимали, новых писем не отправляли.

Synthetic task13 создана и изменена только в прежнем диагностическом аккаунте; обычные runtime business effects после миграции не смешиваются с проверкой неизменности данных во времяDDL. Public create desktop и editor mobile screenshots визуально просмотрены; mobile длинная форма использует внутреннюю прокрутку modal. Другие screenshots сохранены.

## Ограничения

- Единственное реально полученное письмо — ранее согласованный SMTP infrastructure probe (пункт4). Новых тестовых писем в этом rollout не отправляли. End-to-end verification/recovery/invitation emails из нового Java worker до реального получателя пока NOT VERIFIED.
- Full acceptance/status/revocation cycle двух подтверждённых пользователей проверен локальными integration/fixture tests, но не реальными двумя public accounts в этом smoke. Public API/UI доступны; не подменяли verified-email или пользовательские credentials.
- DKIM/SPF/DMARC Authentication-Results по полученному письму не предоставлены. Другие providers/inbox placement не подтверждены.
- Предупреждение Postfix о systemd-resolve-owned spool/etc/resolv.conf сохранено; права не меняли. Единственная предыдущая delivery прошла. Boot ordering private bridge/Postfix и reboot не проверялись.
- Независимый encryption-key escrow по прежнему отложен; protected local key/reference сохранены.

## Evidence

Local `/var/tmp/eg-sharing-smtp-release-20261202T084052Z`; rolloutlog `/var/tmp/eg-sharing-smtp-rollout.log`, browserlog `/var/tmp/eg-sharing-smtp-public-smoke.log`, package/lint/build `/var/tmp/eg-sharing-smtp-{package,release-lint,release-build}.log`.

Server `/home/oolonnad/evagita-releases/first-20261120/sharing-smtp-8a14b7bf2eeb`: guarded deploy script, before/after, window,result,migrationlogs,data hashes,backup log,oldcompose,payload/source snapshot. Root SMTP evidence остаётся в `/var/backups/evagita-mail-activation-20261202T083552Z`.

Durable local copy: `/home/oolonnad/projects/EvaGita-checkpoints/2026-12-02-sharing-smtp-published/` (owner-only). Не удалять артефакты/backup/старые images автоматически.
