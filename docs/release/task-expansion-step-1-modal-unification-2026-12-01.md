# Task expansion — пункт 1: единое окно задач

Дата: 2026-12-01. Статус: LOCAL VERIFIED / NOT PUBLISHED.

## Последовательность и границы разрешения

1. Единое модальное создание/редактирование задач — выполнено локально в этом пункте.
2. Более просторная форма, безопасные активные ссылки в текстах задачи, отдельные ссылки на видеоконференцию и файл — ожидает разрешения.
3. Участники по email зарегистрированных пользователей: согласование прав/принятия приглашения, ownership/access checks — ожидает разрешения. Подтверждение владения email и отправка приглашений зависят от SMTP; нельзя считать произвольный введённый email подтверждённой личностью.
4. SMTP readiness и настройка: ресурсы/исходящая сеть/TLS/SPF/DKIM/DMARC, существующий email outbox, фактическая доставка — ожидает разрешения. A/MX/PTR из сообщения пользователя сами по себе не подтверждают готовность SMTP или доставку. В этом пункте DNS/SMTP/server не проверялись и не менялись.
5. Интеграция уведомлений и приглашений, полный безопасный цикл проверки и подготовка публикации — ожидает разрешения.

Пользователь требует отчёт и отдельное разрешение перед каждым следующим пунктом. Пункты2–5 не начинались. Commit/push/deploy в этом пункте не выполнялись.

## Причина различий и изменение

`TaskWorkspace` открывал editor через showModal() для Dashboard/list, но через show() для detail. CSS detail задавал отдельные position/width/margins и уменьшенные поля. Теперь используется один showModal() на всех страницах; удалены route-specific editor styles, сохранены общие modal styles и стили самой карточки задачи.

Фокус при открытии — название; Tab/Shift+Tab циклически проходят доступные элементы окна, фон недоступен. Escape/крестик/Отмена используют общий closeEditor; dirty draft требует подтверждения, при отмене текст сохраняется. Native dialog возвращает фокус к вызывающему элементу. Существующие saving guard, HTTP409 draft/reload/confirmation, ISO date, tags и routes сохранены. Изменения ширины/новые поля оставлены пункту2.

Изменены frontend/src/pages/TasksPage.tsx, frontend/src/mockup-layout.css, frontend/tests/mockup-fidelity.spec.ts (+60/−22). Это заменяет прежний inline detail editor по новому запросу пользователя, но только в локальном working tree. Production пока остаётся на ранее опубликованной версии.

## Проверки

- npm run lint: PASS.
- VITE_EMAIL_DELIVERY_ENABLED=false npm run build: PASS.
- Два targeted specs: mockup-fidelity.spec.ts и dashboard.spec.ts,203 завершённых успешных теста,0failures,0skipped: по29 на1440×900,768×900,390×844,1024×900,1280×900,1920×1080;360×800 — отдельно12 dashboard +17 fidelity. Это не полный Playwright suite и не backend suite.
- Создание/редактирование на /dashboard, /tasks, /tasks/1: modal state, центрирование, initial focus, keyboard cycle, dirty Escape dismissal/acceptance, focus return и сохранение route. Редактирование с409 также проверено.
- Desktop/mobile screenshots модального редактирования визуально просмотрены; mock API только штатного локального harness, не production auth bypass.
- git diff --check: PASS. HEAD4983295e62ad2cb92fee40d1feb0a0377bf9ebfa и пустой index сохранены;692 посторонних файла побайтово совпали с snapshot перед записью документации.
- Backend/Maven, реальные email/invitation и публичный browser smoke не запускались: scope только локальный frontend. Никаких SSH, контейнерных или production операций.

Диагностика: первый5-case keyboard probe выявил уход Tab из DOM содержимого modal в browser chrome; добавлен явный цикл. Screenshot scenario detail обновлён: background account menu нельзя нажимать при modal. Один ошибочный запуск CLI из корня остановился на duplicate Playwright context, дальнейшие использовали frontend binary. Два длинных прогона были прерваны SIGTERM/exit143 без установленной причины; они не считаются завершённым PASS. Все203 случаи затем завершены короткими запусками; исходный harness config не менялся. Временный config /var/tmp/eg-unified-modal-playwright.config.cjs использовал уже собранный собственный local preview4174, webServer выключен только в этом внешнем config. Использован уже установленный Chromium1255, без установки пакетов или изменения permissions.

Evidence: /var/tmp/eg-unified-modal-results.json, /var/tmp/eg-unified-*.log, /var/tmp/eg-unified-modal-build.log, /var/tmp/eg-unified-modal-final-lint.log. Screenshots: frontend/test-results/unified-*/. Служебные файлы ошибочного root run перемещены из нового test-results/ в /var/tmp/eg-unified-modal-wrong-cwd-results; пользовательские файлы не удалялись.

Следующий шаг после отдельного согласия: пункт2. До него размер и функциональная модель формы не расширяются, участники и SMTP не внедряются.


## 2026-12-01 — публикация после отдельного разрешения

Предыдущее LOCAL/NOT PUBLISHED состояние сохранено как история. Пункты1–2 теперь опубликованы source723f7aa: V10/migrate-repeat-validate, backendhealthy/frontend и14real public checks PASS. [Production receipt и ограничения](task-links-production-2026-12-01.md).
