# Фиксация опубликованного source snapshot — 2026-12-02

Пользователь разрешил отдельный scoped commit опубликованных изменений после ручной приёмки. В scope входят участники задач/V11–V12, transactional invitation email, recovery CAPTCHA, связанные tests и операционные mail helpers с отчётами. Push и новый deployment не выполняются этим действием.

## Связь с работающей версией

Проверены SHA256 всех217файлов production source inventory `a65256608bebe827f88ad8620f10ad747b8c6fbc9e1be90e7a3b5e59e40821e3`: локальные runtime source/build inputs совпадают с опубликованным snapshot. Работающие images были собраны до этого коммита, их labels по-прежнему указывают baseHEAD275f6eb и dirty-snapshot fingerprint. Git фиксация не означает пересборку/перемаркировку images. Backend/frontend production IDs и rollout details — [CAPTCHA receipt](password-recovery-captcha-2026-12-02.md), [участники/SMTP](task-sharing-smtp-production-2026-12-02.md).

Full backend455tests/0failures/errors/skipped и frontend56browserchecks относятся к опубликованному неизменному коду. В текущей задаче повторены frontendlint и11Pythonmailtests:PASS; полный Maven/build/browser не повторялись, поскольку source не менялся. git diff--checkPASS. Ручная приёмка registration/recovery и основного task-sharing flow — [acceptance](task-sharing-acceptance-2026-12-02.md); ограничения live permission/providerchecks сохранены.

## Границы коммита

Включаются только явно перечисленные application source/tests, текстовые deploy/mail helpers/config templates/tests и шесть профильных release docs. __pycache__, сгенерированные screenshots/test-results, private env/key/recipient files, общий ранее незакоммиченный handbook, private UX, backup archives и посторонние infrastructure changes не включаются.

Существующие tracked изменения внеscope: Jenkinsfile,README.md,deploy/.env.example,deploy/docker-compose.production.yml,deploy/nginx/frontend.conf,docker-compose.yml,docs/backup-and-disaster-recovery.md,frontend/Dockerfile,k8s/evagita.yaml. Они сохраняются в worktree. Это source/feature snapshot, не попытка зафиксировать всю накопленную историю DevOps.

Предварительный owner-only checkpoint с HEAD/status, index/unstagedpatch, inventory всех пользовательских файлов и exact scope: `/home/oolonnad/projects/EvaGita-checkpoints/2026-12-02-pre-published-source-commit-141803Z/`. Final commit ID и preservation result сохраняются там после commit; самопривязка документа к ещё не созданномуSHA не подменяется placeholder. Следующий отдельный этап — согласованная независимая custody encryption key и проверка восстановления актуального backup. Secret values для него вGit/чат не передавать.
