# Публикация пунктов1–2: task editor и resource links

Дата:2026-12-01. **PUBLISHED / VERIFIED**, https://evagita.ru.

Пользователь явно разрешил соответствующий commit, публикацию и необходимые перезапуски backend/frontend, затем переход к пункту3.

## Source и сохранность

Source commit `723f7aa2f63e943d7d3b8310d09292e000fa6ed7`. Коммит содержит полный уже применяемый backend source/test foundation и необходимые test helper scripts, поскольку прежний Git HEAD ещё не содержал значительную часть реально работавшего backend. Это воспроизводимый app snapshot (140files,+8395/−315), не утверждение о8395новых строках функциональности task links. Сравнение с deployed RC32source подтвердило runtime отличия только в9файлах: V10, Task model/request/response/controller/service, HttpLink annotation/validator, RecoveryValidation. POM и backend Dockerfile совпали с RC. Frontend фиксирует единую просторную форму и безопасные ссылки.

Jenkins/Kubernetes/Compose/deployment пользовательские изменения, private configs, generated screenshots и общий незакоммиченный handbook в source commit не включались. Scoped helper scripts backup/restore/recovery/migration включены, поскольку нужны для воспроизводимости436tests. Push не выполнялся.

Checkpoint: `/home/oolonnad/projects/EvaGita-checkpoints/2026-12-01-task-links-predeploy-20261201T143822Z`. Сохранены Git status/HEAD/branch, binary patch, staged patch и архив2296untracked entries. SHA256 и список архива проверены. Архив owner-only, ignored secrets/node_modules/.git не включались.

Source fingerprint `cf575e5200239f3c8eb49664b85688cb523a20e91bef109d8fb35355cb7297fe`: SHA256 canonical sorted path→SHA256 JSON inventory185app build files; source commit в labels. Это provenance manifest, не signed BuildKit attestation. Локальный JAR packaged offline из проверенных source; backend tests436/0/0/0 BUILD SUCCESS, frontend lint/release build PASS,217targeted+70controlchecks PASS до публикации. Packaging skipTests не считается новым test run.

## Сервер и артефакты

Подтверждены SSH identityoolonnad, hostnamecv8074019.novalocal, Docker contextdefault/noDOCKER_HOST, активная release DB evagita_first_release и V9. Source V1–V9 SHA256 совпали с серверными. Перед операцией около3902MiB MemAvailable и53GiB free disk.

Три Linux/amd64 image собраны поверх существующих проверенных backend/frontend/Flyway base images, --network=none/--pull=false. В backend заменён только /app/app.jar, во frontend только public dist, в migration добавлены неизменныеV1–V9 и новаяV10. JRE,DB,Rabbit,Nginx/DNS/TLS/secrets не обновлялись. Inherited source labels актуализированы; base IDs указаны как Docker image IDs, не выданы за OCI registry manifest digests.

- `backend`: `evagita-backend:task-links-723f7aa2f63e`, ID `sha256:c2f4eee350dc4f991df86508eed691d83b4c625f13e4af16c958da4cc6bcea68`.
- `frontend`: `evagita-frontend:task-links-723f7aa2f63e`, ID `sha256:0e95b5ce19debac3c72fc930be2a08a055a79b223a1ec468e3f306d9a09c84c9`.
- `migration`: `evagita-migration-runner:task-links-723f7aa2f63e`, ID `sha256:052d4315d275e3e88917c3e80dd67a86aaa81e9ec414c8593a3be2b2fddf53bb`.

JAR SHA256 `2680c9912e83817225dc2b4985e9dac7b0754e2db7fb3a9224edb0a777348351`, payload archive `a7e38da301007d0362c1cbfc8cd11aa460f54b6aad37b900e15483e2945788a8`. Новые JS/CSS identity проверены точно по SHA256 loopback, public index ссылается на `/assets/index-BgaxTmGC.js`.

## Исполнение и data safety

Первый attempt остановился **до остановки backend/изменения БД**: strict CLIvalidate нового набора увидел pendingV10 и вернул ошибку. Это сохранённый диагностический отказ, не successful migration. После анализа подготовлен attempt2: действующийV9artifact валидируется до остановки, новый migrate применяетV10 и затем проходит полныйvalidate. ignoreMigrationPatterns,repair,baseline,clean и обходы validation не добавлялись. Образы повторно использованы только после проверки exact revision/source fingerprint/base labels. Failed prevalidate container/evidence сохранён.

Execution window: start2026-12-01T14:52:26.577240+00:00, deadline15:22:26.577240+00:00. Завершение rollout `2026-12-01T14:53:15.680641+00:00`, без продления.

Остановлен только release backend; инфраструктура и Nginx оставались running. После прекращения app writes снят backup: `BACKUP_PASS /home/oolonnad/evagita-releases/first-20261120/backups/20261201T145229910771Z`. Штатный script проверил pg_dump/pg_restore--list/checksums/COMPLETE; новый production restore не выполнялся, ранее synthetic V10 backup/restore прошёл в436-test suite.

Flyway:10successful history rows, первые9/checksums неизменны, повторныйmigrate no-op, полныйvalidate PASS. Снимки количества строк и aggregate row hashes всех app tables до и после миграции совпали; дляtasks исключались только две новые NULL-колонки. Не извлекались row contents. Схема10 сохранена без удаления/пересоздания данных.

Release Compose изменён только для image references backend/frontend/migration и удаления старого SQLbind уmigration: V1–V10 теперь находятся в immutable migration image. Прежняя host migrations directoryV1–V9 сохранена как history, но больше не активна в новом migration service. Затем подняты только backend и frontend с --no-deps/--pull never. Backendhealthy,OOMfalse,restarts0. Ранее существовавшие прочие containers (ID,image,status,restarts/OOM), networks/volumes и прежние tag mappings сохранены. Новые одноразовые migration containers сохранены для evidence. Работы с legacy deployments не выполнялись.

Original Compose и старые images сохранены для rollback. Автоматический rollback не понадобился. Процедура rollback возвращает предыдущие приложения, не запускает restore/drop/down migration; еслиV10 уже применена, сохраняет её и полный migration artifact. Обратная потеря новых полей через SQL rollback не допускается.

## Public browser verification

**14PASS, pageErrors0**. Нормальный вход существующим synthetic account, без mocks/JWT injection/TLS bypass. Реальное UIcreate201 с conference/file URLs, reload/detail с активными text links, изменение и очистка200. Второй authenticated запрос как отдельная вкладка создал реальный version conflict:409 сохранил draft; отмена server replacement сохранила текст, подтверждение загрузило серверную версию. Modal creation/detail проверены;1440×900/1024×900/390×844 без horizontal overflow. Calendar exact-date route, Secure/HttpOnly cookie,reload,logout204/cookie removal/me401 и disabledSMTP UI PASS.

Создана только диагностическая задача id11 в ранее созданном синтетическом аккаунте; реальные пользовательские records smoke не редактировал. Эти тестовые записи и обычные runtime business effects не подменяют проверку неизменности данных именно во время миграции.

Screenshots `/var/tmp/eg-task-links-deploy-20261201T143822Z/public-*.png`, desktop edit screenshot визуально просмотрен. Evidence local `/var/tmp/eg-task-links-deploy-20261201T143822Z`, server `/home/oolonnad/evagita-releases/first-20261120/task-links-723f7aa-v2/`; первый attempt сохранён рядом без-v2. Backup/config/evidence имеют защищённые permissions.

## Оставшиеся условия и следующий пункт

SMTPworker и email UI остаются выключенными; реальныйSMTP и независимое key escrow не объявляются проверенными. Стабильные private key/reference files не менялись. Автоматизация release DB backup этим обновлением не закрывалась.

Пункт3 начат после rollout: пользователь выбрал **просмотр+смена статуса**, **явное принятие приглашения**, подтверждённый аккаунт получателя. Владелец управляет другими полями, удалением и участниками. Далее — локальная реализация task-scoped permissions без доступа к чужим проектам/заметкам. Новой публикации участников в этом receipt нет.
