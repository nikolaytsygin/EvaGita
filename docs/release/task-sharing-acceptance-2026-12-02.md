# Приёмка участников задач — 2026-12-02

**VERIFIED в перечисленном объёме.** Пользователь разрешил проверку; согласовал приглашение своего подтверждённого аккаунта и самостоятельно выполнял действия получателя. Владелец — отдельный существующий диагностический аккаунт. Его email не подтверждался искусственно; действующий контракт требует подтверждения получателя, не владельца. Пароли пользователя не запрашивались, JWT/verification flags не подменялись.

## Подтверждено

1. Через обычный production UI создана отдельная synthetic задача15 «Приёмка участников — 02.12.2026», начальный статусTODO, без реальных пользовательских данных.
2. Владелец пригласил согласованного получателя: HTTP202, PENDING. Read-only DB query связала invitation с email_outbox: TASK_INVITATION, DELIVERED, attempts1,last_errorNULL. Это подтверждает SMTP acceptance приложением, не само по себе получение в почтовом ящике.
3. Пользователь сообщил об успешном подключении и смене статуса; предоставил screenshot shared task с «В работе».
4. Независимая normalUI owner session подтвердила task15/statusIN_PROGRESS и список участников; сохранён screenshot.
5. Владелец отозвал доступ через UI и confirm dialog: DELETE participant→204, UI«Доступ отозван». Задача сохранена.
6. Пользователь после этого подтвердил: «задача пропала из общих». Отзыв доступа на уровне отображения списка подтверждён.

Новых реальных задач/проектов пользователя не редактировали. Synthetic task15 оставлена у владельца, приглашение отозвано; автоматического удаления/cleanup не было. Source/config/deployment/services в этой приёмке не менялись.

## Границы проверки

- Пользователь не подтвердил отдельную попытку изменить статус из устаревшей страницы после отзыва. Live HTTP rejection такого PATCH **NOT VERIFIED**; не подменяется исчезновением задачи из списка.
- Отдельная live проверка недоступности других owner tasks/projects/notes **NOT VERIFIED**. Локальные integration/fixture tests ранее проверяли permission boundaries; это другое доказательство, не текущая production приёмка.
- Получение invitation email именно в ящике отдельно недвусмысленно не подтверждено; есть SMTP acceptance и успешное присоединение внутри приложения. Не повышать это до inbox-delivery verification без ответа получателя.
- Отказ/истечение/reissue приглашения, третий пользователь и concurrent mutation не воспроизводились в этой manual приёмке.

## Связанный результат восстановления

Ранее пользователь отдельно подтвердил полный ручной сценарий «от процесса регистрации до процесса восстановления доступа к аккаунту через капчу — всё окей». Поэтому registration/email ownership/recovery CAPTCHA flow считается **USER-VERIFIED**. Это уточняет предыдущий manual-E2E-pending статус в отчёте CAPTCHA; агент не извлекал recovery token и не менял пароль пользователя. Ранее замеченные provider React#418/#423 остаются исторически подтверждёнными, пользовательский успех не означает доказанного исчезновения этих exceptions.

## Evidence / Git

Local `/var/tmp/eg-sharing-acceptance-th169eru`: invited.json,created.json,accepted.json,revoked.json,invite/revoke scripts и logs, owner-pending.png/owner-accepted.png/owner-revoked.png. Получательские screenshot/подтверждения — в разговоре с пользователем.

Код не менялся, новые backend/frontend tests/build не запускались: здесь проверка опубликованной версии и docs-only фиксация. Предыдущий release suite455/backend и56/browser fixtures не выданы за новые тесты. Git HEAD275f6eb6edddbccb10e4517033a571f589ad485b/index сохранены, commit/push/deploy не выполнялись. git diff--checkPASS. Добавлен этот отчёт и append в handbook CURRENT-STATE.

Основной пользовательский путь invite→accept→status→revoke→disappear проверен. Следующее предложенное действие — согласованная фиксация опубликованного source snapshot отдельным scoped commit; автоматически commit не создавать.
