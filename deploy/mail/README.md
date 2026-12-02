# EvaGita SMTP — пункт 4

Текущий статус: application invitation email реализован локально; Postfix/OpenDKIM установлены пользователем, DKIM/DMARC DNS проверены, службы masked/inactive. Сертификат и SMTP activation **ещё не выполнены**. Исходный preflight ниже сохранён как история. Публичный backend остаётся на V10 с выключенным worker. Не включать worker и frontend capability до SMTP/TLS/DKIM проверки и отдельной публикации согласованной пары приложения.

## Проверенный preflight 2026-12-02

Read-only SSH, `oolonnad`, `cv8074019.novalocal`. Postfix/OpenDKIM отсутствуют, 25/465/587 свободны. Штатный `sudo -n true` требует интерактивной аутентификации. Контейнеры приложения не менялись.

DNS over HTTPS с сервера (`https://dns.google/resolve`): mail.evagita.ru A →194.226.112.146, MX →10 mail.evagita.ru, SPF →`v=spf1 ip4:194.226.112.146 a mx ~all`, PTR →mail.evagita.ru. DMARC NXDOMAIN. Наличие любых прежних DKIM selectors не утверждается. Обычные локальные UDP DNS-запросы возвращали неполные ответы и не используются как отрицательное доказательство. TCP/25 с сервера до Google/Yandex MX подтвердил SMTP220; писем не отправляли.

## Выбранная минимальная область

Подготовить Postfix + OpenDKIM как исходящий MTA для приложения; не IMAP/POP3 и не общий mailbox hosting. Предлагаемая точка submission — закрытый bridge release-сети, только backend и localhost; публичный relay запрещён. Текущие IP backend/gateway:172.31.42.4/172.31.42.1. Перед активацией подтвердить IPAM и закрепление backend IP, TLS certificate и hostname verification. Не разрешать relay всей Docker/private subnet. `mynetworks` должен быть явным allowlist, дополнительно `smtpd_client_restrictions`/`smtpd_relay_restrictions`; signing failure →temporary refusal, не молчаливое unsigned письмо.

Это проект активации, не описание уже работающей конфигурации. Не изменять действующий Compose/Nginx вслепую. Подготовка пакетов ниже не запускает этот runtime и не меняет маршрутизацию приложения.

## Первый административный шаг

`prepare-mail-host.py` — ограниченная first-install preparation. Запускается только штатным интерактивным sudo на указанном сервере. Сначала создаёт private evidence, проверяет отсутствие существующей почтовой установки/config/ports/policy overrides. Новые mail units маскируются; временный стандартный Debian `policy-rc.d` блокирует package auto-start. При существующей policy выполнение останавливается, она не перезаписывается. Любой upgrade/removal существующих пакетов в plan вызывает STOP. NEEDRESTART_MODE=l предотвращает намеренный restart существующих сервисов этим сценарием.

Устанавливаются postfix/opendkim/opendkim-tools, создаётся DKIM2048 selector `evagita202612`. Private key остаётся исключительно в `/etc/opendkim/keys/evagita.ru/`, владелец opendkim,0700 directory/0600 files. В stdout выводится только публичная TXT-запись. Проверяется сохранность контейнеров и Nginx config/PID. Временная policy удаляется только при совпадении inode+hash; mail units остаются MASKED. При ошибке пакеты/ключи/evidence автоматически не удаляются, rerun не перезаписывает существующий ключ.

Проверено: Python syntax и безопасный отказ без root. **Фактическая установка пакетов NOT EXECUTED / NOT VERIFIED**. Privileged candidate передан в отдельную staging-директорию, checksum совпал; не запускался. Точный path/hash — в release report.

## После подготовки

1. Добавить выведенную публичную DKIM TXT в DNS; проверить её через независимый резолвер с сервера.
2. Подготовить DMARC (`v=DMARC1; p=none; adkim=s; aspf=s`) без несуществующего reporting mailbox. Это начальная observation policy, не reject enforcement. DNS изменение выполняет владелец зоны; private key не передаётся.
3. Проверить DNS A/PTR/SPF, DKIM через opendkim-testkey, получить валидный TLS для mail.evagita.ru. Нельзя отключать certificate/hostname verification и использовать self-signed bypass. ACME/vhost изменение требует отдельного конкретного candidate; текущая подготовка Nginx не меняет.
4. Подготовить и проверить main.cf/master.cf/OpenDKIM config, sender allowlist и private bind. Проверить исходящую и запрещённую relay-попытку до DATA. Затем активировать только новые mail units через обычный sudo.
5. Одно разрешённое пользователем проверочное письмо на согласованный личный адрес; проверить SMTP acceptance, queue result и полученное письмо/Authentication-Results. Пароли, raw MIME/token links и адрес получателя в публичный отчёт не копировать.
6. После SMTP readiness — отдельно согласовать публикацию V11/V12 + backend/frontend и включение worker/capability. Функции verification/recovery не обходятся ради smoke.

## Семантика доставки и сохранность

Приложение использует AES-GCM email_outbox, SMTP I/O вне business transaction,10attempts/backoff/stable Message-ID и scrub. Postfix добавляет свою закрытую mail queue: сообщения в ней содержат текст письма/verification links, поэтому spool должен быть закрыт для обычных пользователей. AES outbox key/reference не копируются в MTA и не меняются. Потеря этого ключа не решается установкой Postfix.

DELIVERED в приложении означает SMTP acceptance, не доказательство inbox placement. Crash после SMTP250 может дать повтор письма; exactly-once не обещается. Ссылка приглашения — `/tasks`, без bearer token; отозванная задача остаётся недоступной, даже если уведомление уже ушло. Send-only setup не подтверждает входящую почту и обработку bounces; существующая MX-запись сама этого не доказывает.

Официальные источники: [Postfix basic configuration](https://www.postfix.org/BASIC_CONFIGURATION_README.html), [relay/access control](https://www.postfix.org/SMTPD_ACCESS_README.html), [TLS](https://www.postfix.org/TLS_README.html). Применимость установленных package defaults проверяется после установки, а не предполагается по этим документам.


## DNS receipt и следующий TLS шаг, 2026-12-02

Operator preparation завершён, public key опубликован; Google/Cloudflare DoH совпали. Скрипт `prepare-mail-host.py` повторно не запускать: он намеренно откажется перезаписывать существующую установку/ключ.

Следующий script `prepare-mail-tls.py` с companion `mail-acme.conf`: обычный interactive sudo, получение отдельного certificate mail.evagita.ru через новый узкий HTTP ACME vhost. Existing website vhosts не переписываются; выполняется graceful Nginx reload, не restart. Перед первым изменением root script проверяет private key identity по public DER fingerprint и оба DNS resolvers; certificate chain/hostname/expiry проверяются после Certbot. Mail units остаются masked. Existing ACME account должен быть единственным, иначе STOP для явного выбора; никаких account keys в отчёт не выводится. Native checks должны пройти на сервере, локальный isolated Nginx test — только предварительная валидация.

При неуспехе не повторять script вслепую: собственный vhost откатывается, certificate/webroot/evidence сохраняются для диагностики. Никаких automatic certificate revoke, app rollback, Docker restart или key rotation.

Точный staging path/hash: [updated report](../../docs/release/task-expansion-step-4-smtp-2026-12-02.md). После TLS подготовить SMTP configs и renewal reload hook: Ubuntu installed default instance **postfix.service**, postfix@-.service с ним конфликтует. Private-only SMTP/TLS/relay validation и единственное тестовое письмо остаются следующей частью этого же пункта4, а не подтверждённым результатом.


## Controlled retry после ACME probe failure

Попытка `/var/backups/evagita-mail-tls-20261202T080234Z` остановилась до Certbot и откатила собственный vhost. Старый candidate superseded: readiness должен ждать exact HTTP200/body без redirect follow после asynchronous reload. Обновлённый helper сохраняет sanitized per-host metadata, bounded wait и позволяет только строго проверенное продолжение известного webroot с сохранением старого probe/evidence. Не удалять webroot/старые логи для обхода guard.

`deploy/mail/tests/test_tls_route.py`:5регрессионных тестов, запуск `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s deploy/mail/tests -v`. Все прошли. Точные актуальные staging path/hash находятся в последней записи release report; original candidate остался для аудита. Если появился unrelated файл/изменился baseline либо сертификат уже существует, script остановится для отдельной проверки вместо перезаписи.

## 2026-12-02 — TLS obtained; private submission activation candidate

Operator receipt: `TLS_PREPARED, MAIL_INACTIVE`, evidence `/var/backups/evagita-mail-tls-20261202T082302Z`, certificate `/etc/letsencrypt/live/mail.evagita.ru/fullchain.pem`. Earlier own probe returned loopback308/public200; direct readiness retry succeeded. Mail units remain masked/inactive at subsequent read-only check.

`activate-mail-host.py` is a first-activation script for this exact server/backend network. It verifies the operator-checked SHA256SUMS, copies candidates to root-only evidence, validates DNS/key identity, certificate chain/hostname/expiry, healthy backend address and original app/Nginx baseline. It preserves backups and retained diagnostic files. Unexpected existing configuration/listeners/queues cause STOP. It converts the distributor public SMTP service to exactly two private, non-chroot listeners; other active inet services cause STOP. `postfix check`, OpenDKIM configuration/key checks run before activation. Only newly prepared Postfix/OpenDKIM units start; no app/container/DB/Nginx changes. A conditional certificate renewal hook reloads only active Postfix for the exact mail certificate.

Relay trust is **only backend172.31.42.4/32**; localhost deliberately cannot relay. Bind is127.0.0.1/172.31.42.1 port2525, no public25/465/587. Local sendmail restricted to root. STARTTLS required, client verifies chain and mail.evagita.ru hostname; SMTP AUTH absent. Sender allowlist permits only no-reply@evagita.ru, DKIM milter failures tempfail. Outbound TLS required; recipients whose MX lack STARTTLS will remain deferred rather than use plaintext. This is not authenticated end-to-end encryption or an inbox-delivery guarantee.

Readiness probes use native host Python, and for the allowed client only a short-lived root `nsenter --target <verified backend PID> --net` process. This joins only the existing network namespace; no application filesystem/process/environment modification or restart. No DATA is sent during activation. Negative localhost relay, positive backend relay and forbidden sender are checked after verified TLS. Private recipient configuration is outside Git and not printed. `smtp-probe.py send` is a separate one-message action with durable exclusive attempt ledger; do not retry an uncertain submission blindly. It is not executed by activation.

On failure after configuration writes the script stops only its new mail services, remasks them, restores prior mail files, and moves failed newly created files into evidence. Keys/certificates/queue/evidence retained. App baseline mismatch requires investigation; it is not automatically reverted. Empty application-specific directory/runtime directory may remain after failure; review before rerun. No automatic application rollback.

Local validation:11 unit tests PASS, AST/root guard PASS. Native installed Postfix parses staged main.cf/master.cf and supports regexp maps; exactly the two intended private inet services confirmed. Full native root checks/service startup/real TLS probes remain **NOT EXECUTED** until operator runs activation. Dynamic backend IP/bridge availability after recreation/reboot remains a deployment dependency for future app rollout; do not claim reboot resilience yet. DKIM signing and actual mail reception require the separate approved-recipient test.

## Recovery CAPTCHA (2026-12-02 publication)

SMTP capability does not bypass anti-abuse checks. The release backend now uses a separate `SMARTCAPTCHA_RECOVERY_ENABLED=true` switch; keep `SMARTCAPTCHA_ENABLED` (login policy) independent. `SMARTCAPTCHA_SERVER_KEY` is injected through a dedicated protected server envfile0600, outside repository and images; `SMARTCAPTCHA_ALLOWED_HOSTS=evagita.ru`. Missing/rejected CAPTCHA stops recovery before email admission (428/400), unavailable provider503; no fail-open SMTP enqueue. Reset-password with an existing valid recovery token is unchanged. Frontend obtains a one-time provider token after428 and discards it after submission. Do not copy tokens/key values into diagnostics.

Full455backendtests/56browserfixturesPASS, actual publicmissing/invalidchecks and widgetdisplay verified. Provideriframe has recorded React#418/#423 exceptions; manualvalidchallenge/recoveryemail remains NOTVERIFIED. The first rollout diagnostic used masked CSRF fromJSON and got403; finalprobe uses rawXSRF-TOKEN cookie likeAxios. Never exempt recovery fromCSRF to make a probe pass. [Production receipt and limitations](../../docs/release/password-recovery-captcha-2026-12-02.md).
