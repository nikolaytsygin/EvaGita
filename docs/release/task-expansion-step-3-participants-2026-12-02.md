# Пункт 3 — участники задач

Дата: 2026-12-02. **LOCAL VERIFIED / NOT PUBLISHED.** Пункт 3 завершён локально; публикация V11 не выполнялась.

## Согласованный контракт

Пользователь выбрал просмотр и смену статуса, явное принятие приглашения подтверждённым аккаунтом. Владелец сохраняет редактирование остальных полей, удаление и управление участниками. Это task-scoped разрешение; оно не открывает проект, каталоги тегов, другие задачи, заметки и настройки владельца. Историческая модель совместных проектов не реализуется этим пунктом.

Срок приглашения — семь дней. До 20 адресов на задачу, без приглашения самого себя. Email нормализуется, существование и подтверждённость чужого аккаунта не раскрываются: одинаковый пустой HTTP 202 для корректного адреса. Получатель связывается с существующим подтверждённым аккаунтом при приглашении. Для отсутствующего или неподтверждённого аккаунта запрос остаётся неактивным; после регистрации/подтверждения владелец должен повторить приглашение. Принятие дополнительно проверяет текущий подтверждённый адрес и ID аккаунта.

Повторное принятие принятого приглашения идемпотентно. Отклонённое, истёкшее или отозванное приглашение принять нельзя. Повторное приглашение обновляет pending-запрос и UUID; действующий accepted-доступ не сбрасывается. После принятия доступ привязан к ID аккаунта, а не переходит другому пользователю при смене адреса. Владелец может отозвать доступ.

## Реализация и границы

- V11 создаёт `task_invitations`: UUID, task/user FK с cascade, уникальность task/email, статусы, timestamps, индекс получателя. V1–V10 не изменены.
- `TaskSharingService` проверяет права в транзакции. Приглашение, принятие, отзыв и смена статуса сериализуются блокировкой строки задачи. Создание задачи с приглашениями атомарно с существующим transactional outbox.
- Статус меняется через существующий `TaskService.updateTask`: taskVersion/409, overdue cycle и событие владельцу сохраняются. Произвольные поля PATCH не применяются. Обычные owner-only API не расширялись.
- В форме создания добавлены email участников. В карточке владельца — список и отзыв. На `/tasks` — раскрываемый раздел «Со мной поделились»: принятие/отклонение и принятые задачи, ссылки и изменение статуса. Личные фильтры, поиск, статистика и календарь сохраняют прежнюю owner-only семантику.
- Нет отдельного доступа участника к обычной `/tasks/:id` карточке владельца: общая задача отображается в разделе `/tasks`. Shared DTO не содержит projectId, каталог тегов или данные участников.
- Loading/error/empty states, повторная загрузка, disabled запросы, обработка 409, семантические кнопки/labels и keyboard controls.
- RecoveryValidation и schema/runner/restore tests синхронизированы с V11. Read-only/key identity/ACL проверки не ослаблены.

## API

Все маршруты требуют штатную авторизацию; CSRF и JWT не изменены. Базовый путь `/api/task-sharing`.

| Метод и путь | Назначение |
|---|---|
| GET `/invitations` | Pending-приглашения текущего подтверждённого аккаунта |
| POST `/invitations/{uuid}/accept` | Принять; 204 |
| POST `/invitations/{uuid}/decline` | Отклонить; 204 |
| GET `/tasks` | Только принятые задачи текущего участника |
| GET `/tasks/{id}/participants` | Только владелец; список запросов/участников |
| POST `/tasks/{id}/invitations` | Только владелец; `{email}`; 202 |
| DELETE `/tasks/{id}/participants/{uuid}` | Только владелец; отзыв, 204 |
| PATCH `/tasks/{id}/status` | Владелец/принятый участник; `{status,taskVersion}`; 204, stale →409 |

POST `/api/tasks` принимает необязательный `participantEmails: string[]`; отсутствие поля сохраняет прежнее поведение. Для последующего управления используется отдельный API.

## Ограничения и следующий пункт

SMTP не настраивался, письмо-приглашение и его постановка в email outbox ещё не реализованы. Интерфейс прямо сообщает об отсутствии почтовой отправки. Проверка владения email не обходится. Поэтому до SMTP пользовательские аккаунты без подтверждения адреса не могут принять приглашение. Следующий согласуемый пункт — SMTP и интеграция почтовых уведомлений, включая шаблон приглашения, доставку и её проверки. Реальные credentials в код/отчёт не включаются.

Новая миграция и участники не опубликованы; публичная версия остаётся на ранее проверенном V10 rollout. К Production в этом продолжении не подключались. Commit/push не выполнялись.

## Проверки

До паузы целевые API/schema/MVC проверки: 24 tests, 0 failures, 0 errors, 0 skipped. Повторный browser run был прерван по просьбе пользователя и не считается полным PASS.

## Сохранность и файлы

HEAD при возобновлении: `275f6eb6edddbccb10e4517033a571f589ad485b`, ветка `feat/dashboard-redesign`. Индекс не изменялся. Все девять посторонних tracked diffs (Jenkins/README/deploy/Compose/backup docs/frontend Dockerfile/Kubernetes) побайтово совпадают с checkpoint перед публикацией пунктов 1–2. SQL V1–V10 не изменены. Приватный UX-документ остаётся исключённым из Git.

Прежний запуск Playwright с output по умолчанию очистил generated artifacts. Из checkpoint восстановлены только 1840 отсутствовавших файлов `frontend/test-results`, без перезаписи существующих. Затем проверены SHA-256 всех 2296 архивных файлов: отсутствующих нет, различия только в намеренно изменённых source/docs пунктов 1–3. Свидетельство: `/var/tmp/eg-sharing-preservation-20261202.json`. Новые прогоны используют отдельные output-подкаталоги.

Изменённые и созданные source/test файлы этого пункта:

- `backend/src/main/java/com/eva/evagita/controller/TaskController.java`
- `backend/src/main/java/com/eva/evagita/dto/TaskRequest.java`
- `backend/src/main/java/com/eva/evagita/exception/GlobalExceptionHandler.java`
- `backend/src/main/java/com/eva/evagita/service/RecoveryValidation.java`
- `backend/src/test/java/com/eva/evagita/controller/TaskControllerTest.java`
- `backend/src/test/java/com/eva/evagita/migration/FlywayMigrationIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/MigrationRunnerIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/TaskResourceMigrationTest.java`
- `backend/src/test/java/com/eva/evagita/service/EmailOutboxBackupRestoreIntegrationTest.java`
- `frontend/src/mockup-layout.css`
- `frontend/src/pages/TasksPage.tsx`
- `frontend/src/types/task.ts`
- `frontend/tests/dashboard.fixture.ts`
- `backend/src/main/java/com/eva/evagita/controller/TaskSharingController.java`
- `backend/src/main/java/com/eva/evagita/dto/TaskInvitationRequest.java`
- `backend/src/main/java/com/eva/evagita/dto/TaskStatusRequest.java`
- `backend/src/main/java/com/eva/evagita/service/TaskSharingService.java`
- `backend/src/main/resources/db/migration/V11__task_invitations.sql`
- `backend/src/test/java/com/eva/evagita/controller/TaskSharingIntegrationTest.java`
- `backend/src/test/java/com/eva/evagita/migration/TaskInvitationMigrationTest.java`
- `frontend/src/api/taskSharing.ts`
- `frontend/src/components/SharedTasks.tsx`
- `frontend/src/components/TaskParticipants.tsx`
- `frontend/tests/task-sharing.spec.ts`

Документация: настоящий отчёт и актуализация двух существующих handbook-файлов: `00-project-master/CURRENT-STATE.md`, `02-product-and-ux/UX-UI-DECISIONS.md`.

Большие списки общих задач пока не имеют отдельной пагинации. Раскрытый блок увеличивает высоту страницы; свёрнутый блок сохраняет desktop workspace без дополнительной вертикальной прокрутки. Горизонтальное переполнение не маскируется скрытием контента. Скриншоты содержат только явно синтетические данные существующего Playwright harness.

## Проверки после возобновления — evidence

- Первый полный backend-прогон: 443 tests, 1 failure, 0 errors, 0 skipped. Единственная причина — historical V9→V10 test запускал latest V11; исправлено явным target(10), проверки сохранности данных/checksums не удалены. Лог `/var/tmp/eg-sharing-full-20261202.log`.
- Первый browser regression: 229 passed, 2 failed из-за desktop vertical overflow после добавления collapsed sharing control. Измерена геометрия; высота списка учитывает дополнительные 58 px и округление. Тестовые assertions не ослаблены.
- Повторный regression после layout correction: 231 passed, 0 failed. 33 проверки × 7 viewport (1440×900, 768×900, 390×844, 360×800, 1024×900, 1280×900, 1920×1080). Лог `/var/tmp/eg-sharing-browser-final-20261202.log`. Это fixtures/mock API, а не production smoke.
- Финальные lint/build после уточнения error-state: PASS. Логи `/var/tmp/eg-sharing-lint-latest-20261202.log`, `/var/tmp/eg-sharing-build-latest-20261202.log`.
- Дополнительный targeted browser run окончательного frontend-кода: **35 passed, 0 failed** (5 сценариев × 7 viewport), включая HTTP 204 принятия + неудачную последующую загрузку. Лог `/var/tmp/eg-sharing-browser-messages-20261202.log`.
- Финальный полный backend-прогон `cd backend && ./mvnw -o test`: **444 tests, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS**, 10:11 min. Включает V10→V11 upgrade, API security/ownership, rollback создания при ошибке приглашения, status/outbox/version, непустую task_invitations в трёх backup/restore targets, recovery/key identity и существующие security/integration tests. Surefire XML totals совпадают с Maven summary. Лог `/var/tmp/eg-sharing-full-final-20261202.log`.
- Docker Compose validation: NOT APPLICABLE, конфигурации в этом пункте не изменялись. Образы релиза не собирались, deploy и production migration не запускались.

Скриншоты окончательного кода: `frontend/test-results/sharing-messages-final-20261202/` (14 PNG: owner/recipient × 7 viewport). Лично просмотрены desktop owner, tablet1024 recipient, mobile recipient, а также ранние desktop/mobile captures. После проверки удалено обрезание shared-панели фиксированной высотой; длинное содержимое доступно. Итоговый regression `frontend/test-results/sharing-final-20261202/` содержит также скриншоты прежних страниц и форм. Browser checks используют установленный Chromium; зависимости не устанавливались.

Примеры артефактов:

- `frontend/test-results/sharing-messages-final-20261202/task-sharing-owner-invites-3cef4-d-explicitly-revokes-access-desktop/task-participants.png`
- `frontend/test-results/sharing-messages-final-20261202/task-sharing-recipient-acc-353a0--task-has-safe-active-links-tablet1024/shared-task.png`
- `frontend/test-results/sharing-messages-final-20261202/task-sharing-recipient-acc-353a0--task-has-safe-active-links-mobile/shared-task.png`

Live authenticated browser с новым backend не запускался; реальные проверки HTTP/API прав и PostgreSQL выполняются через Spring MockMvc/Testcontainers. SMTP production delivery и production V11 rollout — NOT VERIFIED / NOT EXECUTED в этом пункте.

## Итоговая проверка

- Source/test diff: 24 файла (13 изменённых tracked, 11 новых), +707/−23 строк; полный перечень выше. Плюс настоящий новый отчёт и два обновлённых handbook-документа. Удалённых source-файлов нет.
- `git diff --check`: PASS. HEAD `275f6eb6edddbccb10e4517033a571f589ad485b`, staged diff пуст. Commit/push/deploy в пункте 3 не выполнялись.
- Старые пользовательские изменения сохранены. Полный final status и общий tracked diff stat (включает посторонние изменения, не приписывается этому пункту): `/var/tmp/eg-sharing-git-final-20261202.txt`.
- Собственные локальные preview servers завершены; ports 4174/4176 свободны. Пользовательские сервисы не останавливались.
- Следующий этап требует отдельного разрешения по согласованному пользователем порядку: SMTP и почтовые уведомления/приглашения.
