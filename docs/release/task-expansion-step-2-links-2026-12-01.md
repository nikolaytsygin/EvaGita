# Расширение задач — пункт 2: форма и ссылки

Дата:2026-12-01. Состояние: LOCAL VERIFIED; полный Maven suite BUILD SUCCESS. Production не изменялся.

## Разрешение и границы

Пользователь разрешил переход к пункту2 после локального завершения унификации modal в пункте1. Выполняются только более просторная форма, безопасные активные ссылки и отдельные ссылки на видеоконференцию/файл. Участники, приглашения, SMTP и публикация ожидают следующих согласований. Git HEAD4983295e62ad2cb92fee40d1feb0a0377bf9ebfa, index пуст, commit/push/deploy не выполнялись.

## Интерфейс

Один modal для создания/редактирования на Dashboard/list/detail сохраняет центрирование, keyboard cycle/restore и dirty protection пункта1. Ширина увеличена с620 до940px с ограничением viewport, описание с52 до112px. На узком экране форма перестраивается в одну колонку; длинное содержимое прокручивается внутри dialog. Список тегов остаётся компактным.

Два необязательных поля: «Видеоконференция» и «Файл в хранилище». После сохранения карточка показывает действия подключения/открытия файла. Доступ к внешнему файлу задаётся в самом хранилище; сервер EvaGita файл не загружает и не скачивает, не проверяет удалённое содержимое и не выдаёт права на него.

LinkifiedText показывает HTTP/HTTPS и www-ссылки в названии/описании/тегах/названии выбранного проекта, task lists, project task list и тексте уведомлений. В редактируемых input/textarea остаётся обычный текст. React nodes экранируют HTML; dangerouslySetInnerHTML не используется. Внешние ссылки имеют target_blank и noopener/noreferrer; опасные протоколы и userinfo не активируются. Внутренние переходы в карточку задачи сохранены отдельно, вложенных anchors нет. Raw URL остаётся в данных пользователя; публикация содержимого третьим лицам и авто-fetch не выполняются.

## API и хранение

POST/PUT /api/tasks расширены необязательными videoConferenceUrl/fileUrl. Response и Task entity возвращают эти поля. Не менялись пути endpoints, ownership, JWT/CSRF, taskVersion/409 и существующие фильтры.

- Абсолютный HTTP/HTTPS URL, без userinfo, максимум2048символов. Blank/empty — отсутствие ссылки. Ограничения проверяются UI и Bean Validation; URI parser не выполняет сетевых запросов.
- POST: отсутствующие/null/пустые поля сохраняются как SQL NULL.
- PUT: отсутствующее/null новое поле сохраняет имеющееся значение для совместимости со старым клиентом; явная пустая строка очищает ссылку. Непустая строка заменяет значение. URL обрезается по краям, параметры запроса/fragment не удаляются.
- V10__task_resource_links.sql добавляет nullable VARCHAR(2048) video_conference_url и file_url в tasks. V1–V9 не менялись. Миграция применялась только в disposable Testcontainers, не в существующей пользовательской/production БД.

Новая сборка backend требует V10. При будущей публикации необходим согласованный порядок миграция→backend→frontend; выкладывать только frontend с новыми полями поверх прежнего backend нельзя.

## Проверки и связанные ожидания

Targeted backend:54unit tests PASS; FlywayMigrationIntegrationTest2PASS; TaskControllerIntegrationTest44PASS; TaskResourceMigrationTest+EmailOutboxMigrationTest2PASS. Проверены сохранение/повторное чтение, старый PUT, очистка, отказ чужому owner, unsafe URL400, V9→V10 сохранность данных/checksums и idempotence.

Frontend: lint/build PASS;217 targeted Playwright PASS (31×7),0failures/0skipped:1440×900,1024×900,390×844,1280×900,768×900,360×800,1920×1080. Specs: mockup-fidelity.spec.ts и dashboard.spec.ts. Это не полный frontend suite. После финального выравнивания tags fieldset дополнительно56form checks PASS на7viewport; после ограничения слишком длинных текстовых URL ещё14 save/link/security checks PASS на7viewport. URL-токены больше2048символов остаются обычным текстом до разбора завершающих скобок, чтобы исключить дорогую обработку специально сформированной строки. Добавлены save/reload/clear ресурсов, text links, XSS/protocol rejection и сохранение ссылок в409draft. Browser использовал существующий локальный mock harness и установленный Chromium1255, без dependency installation/production auth bypass. Desktop/mobile screenshots просмотрены. Реальный публичный browser smoke не запускался.

Точная проверка схемы синхронизирована сV10 без удаления assertions. CLI runner success image теперь включает V1–V10 и проверяет10записей после обоих запусков; negative artificialV6 сохранён. Image tag стал уникальным, чтобы не перезаписывать имеющийся host evagita-migration-integration:latest. Исторический EmailOutboxMigrationTest8→9 явно target9; проверка полного актуального schema остаётся отдельной. Backup/restore test проверяет актуальную историю10.

Первый полный Maven прогон выявил stale ожиданиеV9 в RecoveryValidation: backup/restore succeeded, затем CLI отверг правильнуюV10. Обновлены точная последняя версия и количество migrations/history на10; schema/ACL/sequence/key/baseline/Hibernate checks не ослаблялись, write APIs не добавлялись. Историческое имя deploy/recovery/validate-v9.sh сохранено, script запускает validator соответствующей версии backend. СтарыеV9release backups должны проверяться соответствующим старым release-tool; новый backend/schema validator требуетV10.

После исправления EmailOutboxBackupRestoreIntegrationTest1PASS/BUILD SUCCESS,94s, включая три восстановления и проверки ключа/доставки в синтетический Mailpit. Это локальные тесты, не настройка релизного SMTP и не backup/restore пользовательской БД. Финальный полный `./mvnw -o test` из backend завершился BUILD SUCCESS:436tests,0failures,0errors,0skipped,10:13min. Запуск выполнен после последнего изменения backend, включая RecoveryValidation. Итоговый log `/var/tmp/eg-step2-full-maven-final.log`. Прерванные при паузе/диагностике Maven команды не считаются успешными сборками.

Evidence: /var/tmp/eg-step2-*.log, /var/tmp/eg-step2-ui-results.json, frontend/test-results/step2-*/. Index/history сохранены, source SQLV1–V9 byte checks PASS. Финальный Git status сохранён в `/var/tmp/eg-step2-git-status-final.txt`. Working tree намеренно остаётся dirty с прежними пользовательскими изменениями и пунктами1–2.

## Следующий пункт

Только по отдельному разрешению: участники по email, согласование прав и принятия приглашения с учётом подтверждённого владения адресом. ДоSMTP-пункта отправка реальных email не настраивается и готовой не объявляется.


## Финальный review

- V1–V9 и посторонние исходные файлы сверены по SHA256 с сохранённым baseline; неожиданных изменений нет. Изменения в затронутых файлах внесены точечно, прежние незакоммиченные части сохранены.
- HEAD4983295e62ad2cb92fee40d1feb0a0377bf9ebfa и пустой index сохранены. Commit/push/deploy не выполнялись.
- Release build после последнего frontend изменения: VITE_EMAIL_DELIVERY_ENABLED=false npm run build PASS. Lint PASS. Подтверждена геометрия tag selector относительно title input; desktop/mobile screenshots просмотрены. Собственный preview4174 остановлен.
- Новая V10 выполнялась только в disposable Testcontainers. Ни существующие пользовательские DB, ни production не изменялись. Полный suite использовал синтетические данные и тестовый Mailpit; релизный SMTP всё ещё не настроен.
- Публиковать только frontend этой версии поверх старого backend нельзя. Нужен отдельный согласованный этап миграции и обновления приложения.

## Файлы текущего пункта

- `backend/src/main/java/com/eva/evagita/dto/TaskRequest.java`
- `backend/src/main/java/com/eva/evagita/dto/TaskResponse.java`
- `backend/src/main/java/com/eva/evagita/model/Task.java`
- `backend/src/main/java/com/eva/evagita/controller/TaskController.java`
- `backend/src/main/java/com/eva/evagita/service/TaskServiceImpl.java`
- `backend/src/main/java/com/eva/evagita/service/RecoveryValidation.java`
- `backend/src/main/java/com/eva/evagita/validation/HttpLink.java`
- `backend/src/main/java/com/eva/evagita/validation/HttpLinkValidator.java`
- `backend/src/main/resources/db/migration/V10__task_resource_links.sql`
- `backend/src/test/java/com/eva/evagita/controller/TaskControllerIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/FlywayMigrationIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/MigrationRunnerIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/EmailOutboxMigrationTest.java`
- `backend/src/test/java/com/eva/evagita/service/EmailOutboxBackupRestoreIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/TaskResourceMigrationTest.java`
- `backend/src/test/java/com/eva/evagita/validation/HttpLinkValidatorTest.java`
- `frontend/src/components/TaskRecord.tsx`
- `frontend/src/components/LinkifiedText.tsx`
- `frontend/src/components/HttpUrlInput.tsx`
- `frontend/src/utils/httpLink.ts`
- `frontend/src/pages/TasksPage.tsx`
- `frontend/src/pages/ProjectDetailPage.tsx`
- `frontend/src/pages/NotificationsPage.tsx`
- `frontend/src/types/task.ts`
- `frontend/src/mockup-layout.css`
- `frontend/tests/mockup-fidelity.spec.ts`

Документация: данный отчёт, CURRENT-STATE, UX-UI-DECISIONS и BACKEND-ARCHITECTURE. Файлы пункта1 остаются сохранёнными и незакоммиченными.


## 2026-12-01 — публикация после отдельного разрешения

Предыдущее LOCAL/NOT PUBLISHED состояние сохранено как история. Пункты1–2 теперь опубликованы source723f7aa: V10/migrate-repeat-validate, backendhealthy/frontend и14real public checks PASS. [Production receipt и ограничения](task-links-production-2026-12-01.md).
