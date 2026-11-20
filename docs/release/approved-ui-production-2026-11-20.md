# Approved Graphite Glass UI — 20 November 2026

Пользователь утвердил шаблоны страниц и явно разрешил реализацию, коммит и применение на production. Это frontend-only обновление First Server Release; исходники backend, API, миграции и security policy не менялись.

## Реализация

- Общий Graphite Glass + Teal слой `frontend/src/approved-ui.css`: поверхности, формы, заголовки, действия, карточки, уведомления, детали, темы и responsive-компоновка. Существующие четыре темы сохранены; новые фоновые изображения не добавлялись.
- Projects: создание в доступном native dialog, Escape/отмена с подтверждением потери черновика, открытие detail, существующие edit/delete.
- Tags: компактные карточки, существующие фильтры и представления; 12 доступных цветовых кнопок и HEX в редакторе.
- Tasks/detail/editor: русские подписи и ошибки, дата DD.MM.YYYY, спокойный overdue indicator по businessDate Dashboard API, прежние фильтры и HTTP409/manual reload сохранены.
- Profile: адаптивные данные/безопасность и переход к оформлению; Appearance: простые surface-превью четырёх тем и отмена несохранённого выбора.
- Login/Register/recovery/verification используют общую графитовую палитру. Реальные API и authentication flow сохранены. Декоративные портрет/рукописный wordmark убраны с Login/Register в соответствии с утверждённым макетом; исходные assets не удалялись.
- Calendar по ранее одобренному решению открывает `/tasks?dueDateFrom=DATE&dueDateTo=DATE`; списка задач под ним нет. Исправлена избыточная высота вложенной цифры CSS-селектором. Daily Notes сохраняют два поля, ручное сохранение и409; изменён только заголовок на русский.
- `VITE_EMAIL_DELIVERY_ENABLED=false` — build-time capability для текущего ограниченного production: recovery request disabled и предупреждение, profile verification actions disabled. Backend остаётся источником правил доставки; reset по существующей действующей ссылке не отключён. По умолчанию capability включена для сред с SMTP; включение доставки требует отдельной настройки и проверки backend/provider.

Новые категории уведомлений, OAuth, upload аватара, команды/участники проектов и backend-возможности из декоративных примеров не добавлялись. Реальные данные не подменены демонстрационными.

## Git scope

Source commit `65e8a17388bc534597880146aee5b00be1d0be7c`, `feat(ui): apply approved Graphite Glass workspace designs`.

В исходном Git HEAD ещё не содержались страницы, cookie-auth frontend, themes и Playwright harness предыдущих этапов. Для собираемого снимка коммит включает 57 frontend файлов (3398 insertions /824 deletions), в том числе эти существующие зависимости и тесты. Это не утверждение, что все изменения созданы в данной задаче. Backend, deployment, private UX document, старые отчёты и generated screenshots в source commit не включались. Полный список: `git show --stat 65e8a17`.

Baseline/evidence: `/tmp/eg-approved-ui-yjeshxz7/`. До коммита сохранены HEAD, полный status, binary tracked patch и SHA256 пользовательских файлов. Побайтовая сверка вне frontend не обнаружила изменений. Результаты Playwright — генерируемые артефакты, обновлены штатным runner.

## Локальные проверки

- `npm run lint`: PASS.
- `npm run build`: PASS, TypeScript/Vite8.3.6.
- `npx playwright test --workers=1`: **340 passed,80 skipped,0 failed**,5.7min. Skips — существующие ограниченные reference screenshot matrices, не скрытые ошибки. Новые10сценариев на7viewport входят в340.
- Повторный focused run `approved-ui.spec.ts`, desktop/mobile: **20 passed**. Reduced-motion исключает захват auth-card в начале появления.
- Viewports:360×800,390×844,768×900,1024×900,1280×900,1440×900,1920×1080;4theme cases и отсутствующий horizontal overflow проверяются существующим harness. Не каждая страница имеет visual matrix на всех7размерах; core-pages visual references используют390/1024/1440, новая detail/auth matrix — все7.
- Снимки Tasks/detail,Projects,Tags,Profile,Login desktop/mobile визуально просмотрены; Login отдельно открыт в Codex browser.
- Первый диагностический прогон остановлен после смены видимых подписей: compiled preview ещё содержал английские labels, поздние workers уже читали русские selectors. Он не считается PASS. Финальный полный прогон пересобрал frontend и прошёл.
- Release build: `VITE_EMAIL_DELIVERY_ENABLED=false npm run build`, PASS; JS `/assets/index-DYx0g9vc.js`.
- `git diff --check`: PASS перед commit/deploy.
- Backend Maven не запускался: backend-код не изменялся. Совместимость проверяется реальным публичным browser/API smoke после rollout.

## Production execution

Результат исполнения и публичной проверки приведён ниже после завершения. Порядок: проверка identity/context/resources/config/image → новый immutable frontend image поверх проверенного существующего Nginx image → отдельный DB backup штатным script → backup Compose → изменение только frontend image → `compose up -d --no-deps --pull never frontend` → identity/HTTP/resource validation. При ошибке предусмотрено восстановление старой Compose-конфигурации и только frontend. Старые images/volumes сохраняются.

### Фактический rollout — PASS

- Новый production image: `evagita-frontend:approved-ui-65e8a17388bc-r2`, Docker ID `sha256:e4fd5d5793f678ebaf41aff6b436d8244e0341043cf615414a60bc28cd24a22d`.
- Новый JS asset совпал с release build: `/assets/index-DYx0g9vc.js`; tar SHA256 `cce0cb45aa09d9de430b0833b7644a067351f01f56aef4f6e0ec3a7b6901881c`.
- Base сохранён: старый RC33 frontend ID `sha256:443d4f34491a76d931d764c3fd6eafeef6a8f62c5ceb059dc123a84da9a295e0`. Build не менял Nginx config: поверх проверенного образа скопированы только статические файлы и source revision label. Нет package install/pull/push и новой сборки backend.
- Production directory/evidence: `/home/oolonnad/evagita-releases/first-20261120/ui-65e8a17-r2/` (`release.json`, `Dockerfile`, `deploy-ui.py`, `build.log`, `rollout.log`, `before.json`, `compose.before.json`, `result.json`). Config backup находится под0700parent, secret data не копировались в репозиторий.
- DB backup: `/home/oolonnad/evagita-releases/first-20261120/backups/20261120T132909025798Z`, `BACKUP_PASS`. Выполнены dump/list/checksums штатного script; новый restore в данной задаче не запускался, не следует считать эту копию отдельным restore test.
- Изменён только `services.frontend.image` серверного release Compose. Backend/PG/Rabbit и все прочие контейнеры сохранили IDs,image IDs,status,restarts,OOM. Network/volume inventories и все существующие image tag mappings сохранены. DNS,TLS,public Nginx,legacy services не изменялись.
- HTTP `/login`200,anonymous `/api/auth/me`401,Actuator404; public asset identity подтверждён.
- Реальный public browser smoke: **10 PASS**,pageErrors0. Обычный login существующим synthetic test account,Secure/HttpOnly cookie,создание проекта реальным API через UI,detail,6pages на1440/1024/390 безoverflow,calendar exact-date navigation,logout/cookie removal,SMTP disabled UI. Новый project `UI smoke <timestamp>` — диагностическая запись в тестовом аккаунте; пользовательские записи не удалялись.
- Скриншоты: local evidence `public-*.png`; первые capture некоторых страниц оказались в loading state. Поэтому дополнительно выполнен read-only ready-capture с ожиданием задач/проектов/Calendar/Notes; окончательные изображения имеют префикс `ready-`. Не выдавать ранний loading capture за проверку загруженных карточек.
- Codex browser отдельно показал actual public Login после rollout.

### Первая попытка и rollback

Первая попытка `ui-65e8a17/` была остановлена проверкой frontend identity. При распаковкеtar с umask077 публичныеdist files получили600,dirs700. Nginx worker не мог читать assets. Это ошибка процедуры подготовки этой задачи, не backend/auth/API.

Автоматический rollback вернул original Compose и старый RC33 frontend; старый сайт снова отвечал. Логи первой попытки и ошибочныйimage сохранены. Исправлена только staging подготовка: каждый publicdist directory0755,file0644; symlinks запрещены. Private staging/config/backup permissions не расширялись. Вторая попытка использовала новыйtag `-r2` и новыйevidence dir; rollback старогоimage фактически был исполнен, а не только написан.

### Воспроизведение / возврат

Сборка source commit: из frontend `VITE_EMAIL_DELIVERY_ENABLED=false npm run build`. Release image использует проверенный существующий RC33 image (неmutable nginx latest) иCOPY publicdist с нормализованнымиpermissions. Reference image не опубликован вregistry. Source commit и tar/checksum/remoteDockerfile/release.json связывают код,buildflag и runtimeID.

При необходимости отдельного возврата: восстановить `compose.before.json` изr2 evidence поверх releasecompose, выполнить прежнийComposecommand с тем же runtime.env и **только** `up -d --no-deps --pull never frontend`, затемHTTP/browser checks. Не запускать down,не удалятьvolumes,не запускатьmigration. ПубличныйNginx менять не требуется. Повторять deploy script поверх установленногоtag нельзя: preflight специально остановится.

Ограничения First Server Release сохраняются: SMTP provider отсутствует; внешнийkey escrow и автоматическийbackup новойDB не закрыты этойUX-задачей. ПолныйbackendMaven,stress/soak,OAuth,новыефоны и отсутствующиеbackendfeatures не выполнялись/не добавлялись. Наproduction проверены1440/1024/390;7viewport/4theme coverage относится к локальномуfixture suite.

Ready-capture завершён: **8 дополнительных PASS**,18 загруженных page/viewport screenshots,0pageErrors. Первый дополнительный capture остановился на слишком точном accessible-name selector поля заметки: label включает счётчик символов. Исправлен только диагностический selector; приложение и образ не менялись. Итоговые `ready-desktop-projects.png`, `ready-tablet-tags.png`, `ready-mobile-tasks.png` визуально просмотрены после загрузки данных. Для синтетического аккаунта отсутствие тегов — реальноеempty state, не ошибка или mock.

Финальная побайтовая проверка baseline внеfrontend:0changed,0missing (до создания данного нового отчёта). Все исходные backend/deployment/docs пользовательские файлы сохранены. Source commit содержит только frontend snapshot; этот отдельный отчёт фиксируется вторым documentation commit. Git push не выполняется. Рабочее дерево намеренно остаётся dirty с прежними пользовательскими изменениями; чистое дерево не является результатом этойзадачи.
