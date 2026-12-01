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


## 2026-11-20 — повторная публикация структуры по утверждённым макетам

**PUBLISHED / VERIFIED.** После замечания пользователя о несоответствии прежнего варианта макетам подготовлена новая структура, затем получено отдельное разрешение «публикуй».

- Source commit: `56d3ea1df156f6f6f6f1b871286d6c5ff176ca9f`; 27 файлов, +894/−238. Изменения: колонки списка задач и компактные фильтры, меню действий, встроенный редактор карточки, компактные Projects/Tags/Notifications, три блока профиля и общий workspace. Правила Calendar exact-date navigation, Daily Notes и HTTP409 сохранены. Отдельный local UI-preview и Vite mode env включены в source commit; их private env/key не включены.
- Production frontend image: `evagita-frontend:mockup-fidelity-56d3ea1df156`, ID `sha256:0dc96711da8761a2a4d7717086bde8d3d62c0fb341f0cd683f765218b9734ae4`. Старый `sha256:e4fd5d5793f678ebaf41aff6b436d8244e0341043cf615414a60bc28cd24a22d` сохранён для отката.
- JS `/assets/index-gir2jF5z.js`, SHA256 `5fdb84d53507e2430e15598f6b0f9b6cb43a5e57f729b257d8f609d89fde4d48`; CSS `/assets/index-CV7HStlb.css`, SHA256 `379cc63a45e26af2b6b36dc6a00d74c1d3f1edec2f4d7ee134cd15da7303d57a`. Loopback-проверка сверила оба файла, публичный index содержит новый JS. Dist archive SHA256 `6e36b71299f38ae8a393fdf5783417ebd073777c87e7c9cccc7923f801df954c`.
- Локальный evidence: `/var/tmp/eg-ui-publish-a7jk2ew5`. Серверный: `/home/oolonnad/evagita-releases/first-20261120/ui-mockup-56d3ea1/`. Сохранены исходный Compose, resource inventory, rollout/build logs, execution window, release metadata и result.json.
- Перед переключением: `BACKUP_PASS /home/oolonnad/evagita-releases/first-20261120/backups/20261120T193016734955Z`. Проверены dump/list/checksums, новый restore в этой публикации не выполнялся.
- Build поверх текущего проверенного frontend image: только статические файлы, без pull, package install и изменения Nginx. Изменено только `services.frontend.image`, выполнен `compose up -d --no-deps --pull never frontend` с явным project name. Остальные containers (ID/image/status/restarts/OOM), networks, volumes и прежние tag→ID mappings остались неизменными. Backend/PG/RabbitMQ/DNS/TLS/public Nginx не изменялись.
- Откат подготовлен: восстановить сохранённый `compose.before.json` в release Compose и штатной командой с теми же project/env-file пересоздать только frontend. Автоматический откат не потребовался. Старые образы и данные не удалялись.

### Фактические проверки текущего состояния

- `npm run lint`: PASS.
- `VITE_EMAIL_DELIVERY_ENABLED=false npm run build`: PASS.
- `playwright test tests/mockup-fidelity.spec.ts tests/dashboard.spec.ts --workers=1 --output=test-results/publish-fidelity`: **154 passed, 0 failed, 0 skipped**, 2.4min. Это завершившийся targeted run, не полный Playwright suite.
- Реальный публичный browser smoke: **12 PASS**, pageErrors0; обычный вход существующим синтетическим аккаунтом без mock/token injection, www→apex, Secure/HttpOnly cookie, reload, Tasks/Projects/Tags/Notifications/Profile на1440×900/1024×900/390×844, редактор задачи, Calendar→date-filter, keyboard account menu, logout204/cookie deletion/me401, отключённая SMTP UI.
- Первый диагностический public smoke дошёл до всех screenshots и редактора, затем остановился по timeout из-за неправильного selector: gridcell сам является button, вложенного button нет. Исправлен только внешний smoke script; повторный полный smoke завершился exit0/12PASS. Application code после source commit не менялся.
- 16 public screenshots: `/var/tmp/eg-ui-publish-a7jk2ew5/public-*.png`; Tasks/detail/Profile desktop и Tasks mobile визуально просмотрены. Использованы реальные данные синтетического аккаунта, новые записи/изменения данных в этом smoke не создавались.
- Публичные HTTP проверки: login200, anonymous me401, Actuator404. TLS проверялся штатно, ignoreHTTPSerrors не использовался.
- `git diff --check`: PASS. Побайтовая сверка695 исходных tracked/untracked файлов перед записью этого receipt:0changed,0missing; index после source commit пуст. Посторонние пользовательские изменения сохранены. Push не выполнялся.
- Backend Maven не запускался: backend-код в этой задаче не изменялся. Полный Playwright suite повторно в этой публикации не запускался. Не заявляется pixel-perfect автоматическое сравнение с растровым макетом; фактические production screenshots сохранены для приёмки.

SMTPprovider и внешнее key escrow по прежнему отложены по решению пользователя, email delivery остаётся отключённой. Автоматизация backup новой release DB не закрывалась в этой UX-публикации.


## Layout follow-up — исправление списка и высоты заметок

Source commit `497fe9a6528f8fd184aad5957db8c3dcd6f5f572`: три файла (`frontend/src/mockup-layout.css`, `frontend/src/pages/TasksPage.tsx`, `frontend/tests/mockup-fidelity.spec.ts`), +43/−23. Удалены неинтерактивные декоративные кружки, дублирующие статус. Ширина последней колонки согласована с кнопкой действий, дочерние элементы могут сжиматься; горизонтальная прокрутка списка отключена. Заголовки колонок выровнены с содержимым. Поля Daily Notes делят доступную высоту правой панели, сохраняя адаптивную компоновку и прежнюю business logic.

Проверки перед публикацией: lint PASS,77 targeted tests PASS; после последнего изменения выравнивания —14 повторных tests PASS на7viewport, production build с email delivery disabled PASS. Регрессия проверяет внутренний scrollWidth/clientWidth, отсутствие выхода элементов за контейнер и отсутствие большого пустого промежутка перед действиями заметок. Полный backend/Playwright suite в этом точечном исправлении не запускался.

Публикация выполнена в предыдущей сессии 20.11.2026: `evagita-frontend:layout-fix-497fe9a6528f`, image ID `sha256:cb7d66759940fe33ce02542a1df108986a9254999e1838b1dcaf4034af4d103c`. Только frontend, без pull и изменения backend/БД/Nginx. По rollout receipt прочие containers/images/restarts/OOM, networks/volumes и прежние tags сохранены. Старый image `sha256:0dc96711da8761a2a4d7717086bde8d3d62c0fb341f0cd683f765218b9734ae4` и `compose.before.json` сохранены для отката. Backup: `BACKUP_PASS /home/oolonnad/evagita-releases/first-20261120/backups/20261120T200557778338Z`; dump/list/checksums проверены, новый restore не выполнялся.

Evidence: `/var/tmp/eg-layout-publish` и серверный `/home/oolonnad/evagita-releases/first-20261120/ui-layout-fix/`. Public browser smoke **12 PASS, pageErrors0**: реальные формы,1920×1080/1024×900/390×844, внутренний overflow списка и использование высоты заметок, Calendar/date filter, inline editor, logout204/cookie deletion/me401. Во время завершения отчёта 01.12.2026 просмотрены сохранённые desktop/mobile screenshots; свежий публичный GET `/login` подтверждает те же assets `/assets/index-BeHKrU8s.js` и `/assets/index-BJfBtw3R.css`. Повторный authenticated browser smoke 01.12 не запускался; сохранённый результат не выдаётся за новый прогон.

`git diff --check` PASS. Посторонние пользовательские изменения сохранены; index был пуст перед записью receipt. Push не выполнялся. SMTP/escrow и прочие эксплуатационные ограничения из предыдущих разделов этим фиксированием не закрываются.


## 2026-12-01 — task editor: центрирование, дата и компактные теги

**PUBLISHED / VERIFIED.** Source `f20cb4d7d28848e02164f7e47e4df20b6a232df3`, три файла: `frontend/src/components/DateInput.tsx`, `frontend/src/mockup-layout.css`, `frontend/tests/mockup-fidelity.spec.ts`, +36/−7. Пользователь сообщил о нижнем положении create dialog, невидимой выбранной дате и больших промежутках тегов.

Причины и исправления:
- `.task-form-section` задавал нижний margin обычной секции для native modal. `.task-editor:modal` теперь имеет fixed/inset0/margin auto и ограниченную viewport высоту с внутренней прокруткой. Встроенный detail editor не переводился в modal и сохраняет своё позиционирование.
- DateInput скрывал native value и рисовал отдельный декоративный слой, исчезавший при focus. Убраны overlay/transparent color; нативное date field показывает значение и при focus. Формат задаётся браузером/локалью, API по прежнему получает ISO `YYYY-MM-DD`. Публичный ru-RU smoke показывает15.12.2026.
- Checkboxes наследовали min-height/padding текстовых полей. Теперь16×16, строка28px, gap4px; большой список ограничен по высоте. Выбор тегов сохранён.

Проверки: final lint PASS, release build с `VITE_EMAIL_DELIVERY_ENABLED=false` PASS; **84 targeted Playwright tests PASS,0failed,0skipped**,1.9min на7viewport. Новая проверка измеряет центр/границы modal после раскрытия тегов, расстояние строк, выбор checkbox, значение даты при focus. HTTP409 draft/reload/confirmation и ISO request checks сохранены; старый assertion декоративного date span заменён на точное значение native field.

Первый диагностический запуск прерван: Snap Chromium не запускался (`snap-confine`, missing permitted `cap_dac_override`). Использован уже установленный `/home/oolonnad/.cache/ms-playwright/chromium-1255/chrome-linux64/chrome` через существующий `PLAYWRIGHT_CHROMIUM_PATH`; пакеты/системные права/конфигурация harness не менялись. Следующий диагностический запуск выявил устаревший selector удалённого span и прерван после анализа. Финальный84-test run завершился exit0 после исправления assertion. Нативное OS popup через мышиный icon отдельно не автоматизировалось; native input value/focus/rendering проверены, новый custom picker не добавлялся.

Production image `evagita-frontend:editor-fix-f20cb4d7d288`, ID `sha256:906af7c5badd14e87944d5ed1dbd7820cd673c83a44578c03f2f143060d35aff`. JS `/assets/index-DmwC_pV1.js`, CSS `/assets/index-DCNY4zJv.css`. Exact asset SHA verified loopback; публичный index содержит новую сборку. Старый image `sha256:cb7d66759940fe33ce02542a1df108986a9254999e1838b1dcaf4034af4d103c` и original Compose сохранены. Обновлён только frontend штатным `compose up -d --no-deps --pull never frontend`, без backend/БД/API/Nginx изменений. Rollout receipt подтвердил сохранность других container IDs/image/status/restarts/OOM, networks/volumes и прежних image mappings. Backup: `BACKUP_PASS /home/oolonnad/evagita-releases/first-20261120/backups/20261201T132400277759Z`; dump/list/checksums PASS, новый restore не выполнялся. Откат не потребовался.

Реальный public browser smoke **13 PASS, pageErrors0**: обычный вход существующим synthetic account, центрирование create modal/дата при focus, navigation и5pages на1920×1080/1024×900/390×844, detail editor, Calendar date filter, keyboard menu, logout204/cookie removal/me401, SMTPdisabled UI. Дата введена в незавершённый draft, затем закрыта штатным подтверждением, без создания/изменения задач. В тестовом аккаунте нет тегов; compact3-tag dropdown проверен локальным fixture на7viewport, не выдаётся за проверку реальных публичных тегов.

Evidence `/var/tmp/eg-editor-publish-20261201`, серверный `/home/oolonnad/evagita-releases/first-20261120/ui-editor-f20cb4d/`. Сохранены release metadata, script, archive, before/result inventories, backup/rollout logs,13-check browser result и screenshots. Public new-task dialog и local desktop/mobile compact-tag screenshots визуально просмотрены.

`git diff --check` PASS;692 посторонних файла побайтово совпали с baseline перед receipt. Предыдущие пользовательские изменения и private files не затронуты, index после source commit пуст. Backend/Maven и полный Playwright suite не запускались: scope только frontend editor. Push не выполнялся; SMTP/escrow и прочие эксплуатационные ограничения остаются прежними.
