# CAPTCHA для восстановления пароля — 2026-12-02

**IMPLEMENTED / PUBLISHED**, https://evagita.ru/forgot-password. Backend rejection/configuration VERIFIED; real widget display VERIFIED WITH PROVIDER ERRORS. Настоящее успешное прохождение CAPTCHA и получение recovery email остаются **NOT VERIFIED** до ручной проверки. Пользователь разрешил реализацию, тестирование и публикацию; автоматического решения CAPTCHA и отправки новых тестовых писем не было.

## Реализация

Отдельный flag `SMARTCAPTCHA_RECOVERY_ENABLED` → `smartcaptcha.recovery-enabled` (defaultfalse). Он не включает автоматически CAPTCHA входа. Production recoveryflag=true, прежний SMARTCAPTCHA_ENABLED=false сохранён; обычный вход проверен отдельно. YandexSmartCaptchaVerifier требует serverkey/проверяет ответы, если включён хотя бы один сценарий. Serverkey из существующего защищённого локального config передан в отдельный server-side envfile0600 вне Git и image payload; значения нигде не выводились. Allowedhosts=evagita.ru, canonical www redirect сохранён. Другие JWT/AES/SMTP secrets не менялись.

POST /api/auth/forgot-password получает дополнительный optionalcaptchaToken. При включённой защите до обращения к PasswordRecoveryService:
- отсутствующий/пустой token →428 CAPTCHA_REQUIRED;
- слишком длинный (>8192) или отвергнутый token →400 CAPTCHA_INVALID;
- provider unavailable →503 CAPTCHA_UNAVAILABLE;
- VERIFIED →прежний neutral202 recovery flow, одинаковый для eligible/unknown аккаунта.

Validation calls дополнительно ограничены15/IP/min через существующий bounded EmailVerificationRateLimiter. Прежние recovery limits15/IP/min и3/email/min сохранены. CSRF не отключался и SecurityConfig не менялся. Token не попадает в URL/логи; Forgot.toString остаётся redacted. Reset-password по полученной одноразовой ссылке не расширялся и не обходился.

Frontend после первого428 показывает существующий SmartCaptchaWidget; email сохраняется, безtoken повторный submit локально блокируется. Полученный token отправляется JSON-полемcaptchaToken; после попытки сбрасывается, включая network/provider errors, чтобы не переиспользовать одноразовый token. Сообщения required/invalid/unavailable/429 различаются; успешно запрошенное письмо не объявляется гарантированно доставленным.

Используется существующий provider endpoint/HTTPS client с bounded timeout, без нового dependency. Семантика status/host и одноразовых token: [Yandex validation](https://yandex.cloud/ru/docs/smartcaptcha/operations/validate-captcha). В отличие от рекомендуемого в некоторых provider-примерах fail-open, для recovery сохраняется fail-closed: outage не разрешает постановку письма в очередь.

## Файлы

Изменены8existing source/test files:
- backend/src/main/java/com/eva/evagita/controller/PasswordRecoveryController.java
- backend/src/main/java/com/eva/evagita/security/SmartCaptchaProperties.java
- backend/src/main/java/com/eva/evagita/security/YandexSmartCaptchaVerifier.java
- backend/src/main/java/com/eva/evagita/service/EmailVerificationRateLimiter.java
- backend/src/main/resources/application.properties
- backend/src/test/java/com/eva/evagita/migration/EmailVerificationIntegrationTest.java
- frontend/src/api/auth.ts
- frontend/src/pages/PasswordRecoveryPage.tsx

Созданы backend/src/test/java/com/eva/evagita/controller/PasswordRecoveryCaptchaTest.java и frontend/tests/recovery-captcha.spec.ts. Также добавлен этот отчёт, актуализированы handbook Current State/authentication и deploy/mail/README.md. Ни SQL V1–V12, ни authentication/CSRF rules, ни repository deployment YAML не изменялись.

## Проверки

- Final `backend/./mvnw -o test`: **455tests,0failures/errors/skipped,BUILD SUCCESS**,6:08min, завершён16:28:38МСК. Includes missing/invalid/unavailable/verified/oversized/rate-limit/recovery-only configuration и реальный MVC+DB admission/CSRF integration; provider/outbox в соответствующих test fixtures mocked, это не real Yandex success token.
- `./mvnw -o -DskipTests package`: PASS, separatepackaging, не дополнительныйtest run.
- Frontend lint/release build с email capability=true: PASS.
- Playwright recovery+CAPTCHA: **56PASS** на7viewports (1440,768,390,360,1024,1280,1920). Provider mocked исключительно в isolatedtest fixture; не production bypass.
- Production Compose candidate config-q/FlywayvalidateV12: PASS.
- Public real API negativechecks:428 CAPTCHA_REQUIRED и400 CAPTCHA_INVALID, легитимный cookie/header CSRF; валидныйtoken не отправлялся, email не ставился через эти запросы.
- Public actual Yandex widget/frame/slider instruction проверены на1280×900/390×844; screenshots визуально просмотрены, mobile horizontaloverflow0. Изначальная iframe-visible проверка снимала ещё неотрисованныйdesktop frame; finalshot ждёт slidertext и окончаниеinitialpaint.
- Public normal login200/dashboard/sharedsection/logout204/cookieremoved/me401: **5PASS**, existing syntheticaccount, normalUI, без mocks/JWT injection/TLS bypass. Новые задачи/пользователи этим smoke не создавались.
- Backendhealthy/restarts0/OOMfalse, host Nginx/Postfix/OpenDKIMactive.
- git diff--checkPASS; HEAD/index сохранены.

### Сохранённые неуспешные попытки

Первыйlint остановился на useCallback, ссылавшемся на объявленный ниже setError; declaration перенесена, final lintPASS. Первые browsertest attempts имели неверные imports изdashboard.fixture; исправлены на реальные installDashboardMocks иtest/expect изPlaywright, final56PASS.

Первый fullMaven run:455tests/1failure — новый integrationtest ожидал реальную email_outbox row, хотя существующая fixture использует @MockitoBean EmailOutbox. Исправлен сам ошибочный test expectation: no mail calls/recoverytokens до CAPTCHA, один sendRecovery call и один DBtoken после успешной проверки; прежние tests не удалялись. Полный suite заново выполнен и весь прошёл.

Первая production попытка подняла healthy новый backend, но Python negativeprobe отправлял masked token изJSON /api/auth/csrf. SPA-CSRF ожидает rawXSRF-TOKEN cookie; Axios withXSRFToken делает это штатно. Probe получил403empty и ошибку JSON parsing; guarded rollback вернул прежние backend/frontend, без DBrestore/secret/infra changes. Старые artifacts сохранены. Причина подтверждена отдельными безопасными empty-email запросами: maskedheader403, cookieheader202; писем не создали. Исправлен только diagnosticprobe, не SecurityConfig/application CSRF.

Повторная публикация использовала exact existing candidate image IDs после проверки fingerprint/base/revision labels; rebuild не выполнялся. Новая evidence directory-v2, уникальный validationcontainername. Прежнее окно start13:30:14.181430Z/deadline14:00:14.181430Z сохранено, не продлевалось. Finalrollout13:33:36.427037Z (16:33:36МСК).

### Provider errors / ограничения

Реальный Yandex iframe выдаёт две pageerror exceptions React#418/#423; stack source `https://smartcaptcha.yandexcloud.net/react-with-dom-and-polyfills.18.2.0.min.js`, а не bundleEvaGita. Они воспроизведены и без reducedMotion. Виджет после них отрисовываетslider; автоматического прохождения/проверки работоспособностиchallenge не выполняли. Initial browser runfail на pageerrors сохранён; final классифицирован **PASS_WITH_PROVIDER_ERRORS**, счётчик2 не скрыт/не обнулён. Это не полностью чистая browser verification и не доказательство безвредности provider exceptions. До ручного успеха нельзя объявлять полный recovery email E2E VERIFIED. Не патчили/не подменяли стороннюю библиотеку.

Имеющийся serverkey дал на diagnostic invalidtoken HTTP200/statusfailed/invalidtoken без authenticationerror; это подтверждает связь сprovider, но само по себе не доказывает успешный validtoken или соответствие keypair. Нужен ручной сценарий наevagita.ru: email→submit→CAPTCHA→submit→получение recoveryletter→смена пароля своего тестового аккаунта. Без настоящего успешного challenge дальнейшее письмо агентом не запрашивалось.

## Release / сохранность / rollback

Source fingerprint `a65256608bebe827f88ad8620f10ad747b8c6fbc9e1be90e7a3b5e59e40821e3`, dirty source snapshot (baseHEAD275f6eb6edddbccb10e4517033a571f589ad485b); новогоcommitнет. Runtime source comparison с предыдущим8a14b7bf2eeb меняет только7main/frontend files этого сценария. Sourceinventory/source-snapshot.tar.gz сохранены, private envfile не включён.

| Role | Tag | Docker image ID |
|---|---|---|
| Backend | evagita-backend:recovery-captcha-a65256608beb | sha256:54f82b7a2ed6704923bdbd170fcb0aee5263c1bb58a9d84f395bd48a4e3c0b84 |
| Frontend | evagita-frontend:recovery-captcha-a65256608beb | sha256:ba7543b6f7e5d85916635e3733a7264eed3fea2515c0889dad485f271ee047e5 |

ImagesLinux/amd64, --network=none/--pull=false поверх предыдущих exactreleaseimages; IDs не registry manifest digests. Source fP/base/revision labels проверены. Migration image неизменён, только validationV12, не migrate. Репозиторий/server Compose отличаются штатно: изменён только runtimecompose images двухservices и backend.env_file с узкойCAPTCHAконфигурацией. SMTP worker/staticIP/private hostname binding сохранены.

Перед каждой попыткой backend остановлен для consistentbackup. Finalbackup: `/home/oolonnad/evagita-releases/first-20261120/backups/20261202T133301620247Z`, BACKUP_PASS/dump-list/checksums/COMPLETE. Existingdata aggregate hashes/history совпали во время остановки до запуска нового приложения. БД/roles/schema/volumes не пересоздавались; SQLмиграции не запускались. Firstattemptbackup также сохранён в его backup.log. После старта обычные runtime businesseffects допускаются; это не обещание неизменности всех записей после открытия приложения.

Существующие unrelated containers (ID,image,status,restarts/OOM), networks/volumes и прежние tags сохранены обеими процедурами. Oldcompose/images не удалены. Rollback возвращает прежние backend/frontend config/images; не восстанавливает/не удаляет данные. Он уже успешно сработал в первой попытке; finalrollback не потребовался. Backup/secret files остаются protected; отдельный encryption key не менялся.

До docs append проверены SHA256 всех2875existinguserfiles: missing0, изменения только8целевыхexistingfiles. Остальные пользовательские файлы/HEAD/index совпали. Новые тесты и docs — намеренные additions; исходные preexistingdirty Jenkins/Compose/Kubernetesetc сохранены, git add/commit/push не выполнялись.

## Evidence

Local `/var/tmp/eg-recovery-captcha-tnkmvbrp`, logs `/var/tmp/eg-recovery-captcha-{full,full-final,targeted,lint-final,release-build,package,browser-verified,rollout,rollout-v2,public-final,login}.log`. Final JSONpublic-captcha.json=PASS_WITH_PROVIDER_ERRORS, public-login.json=PASS; provider errors in widget-errors.json/widget-default-errors.json. Negativeclient fullresult server-v2-negative-captcha-probe.log. Screenshots public-captcha-desktop.png/mobile.png.

Server failedattempt `/home/oolonnad/evagita-releases/first-20261120/recovery-captcha-a65256608beb`, finalattempt samepath`-v2`; private CAPTCHA envfile under `.config/evagita-first-20261120/`,0600, не врепозитории.

Durable local checkpoint `/home/oolonnad/projects/EvaGita-checkpoints/2026-12-02-recovery-captcha-published/` (owner-only), содержитsource/artifact/evidence, не serverkey. Следующий шаг — ручная CAPTCHA/recovery delivery приёмка, без автоматического изменения providerнастроек или следующих UXэтапов.
