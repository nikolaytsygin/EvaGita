import { test, expect } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'
const invitation = { id: '00000000-0000-0000-0000-000000000001', taskId: 99, taskTitle: 'Общая задача', ownerName: 'Владелец', email: 'visual@example.test', state: 'PENDING', expiresAt: '2026-12-08T12:00:00Z' }
const shared = { id: 99, title: 'Общая задача', description: 'Документы https://example.test/docs', status: 'TODO', priority: 'HIGH', dueDate: '2026-12-10', videoConferenceUrl: 'https://example.test/meet', fileUrl: 'https://example.test/file', taskVersion: 4, ownerName: 'Владелец' }
test('recipient accepts and changes only status with version; shared task has safe active links', async ({ page }, info) => {
  await installDashboardMocks(page)
  let accepted = false, done = false
  await page.route('**/api/task-sharing/**', async route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/accept')) { accepted = true; await route.fulfill({ status: 204 }); return }
    if (path.endsWith('/status')) { expect(route.request().postDataJSON()).toEqual({ status: 'DONE', taskVersion: 4 }); done = true; await route.fulfill({ status: 204 }); return }
    await route.fulfill({ json: path.endsWith('/invitations') ? (accepted ? [] : [invitation]) : (accepted ? [{ ...shared, status: done ? 'DONE' : 'TODO' }] : []) })
  })
  await page.goto('/tasks')
  const panel = page.getByRole('region', { name: 'Со мной поделились', exact: true })
  await panel.getByText('Со мной поделились', { exact: false }).first().click()
  await expect(panel.getByText('Приглашает Владелец.', { exact: false })).toBeVisible()
  await panel.getByRole('button', { name: 'Принять приглашение', exact: true }).click()
  await expect(panel.getByRole('link', { name: 'Видеоконференция' })).toHaveAttribute('href', 'https://example.test/meet')
  await expect(panel.getByRole('link', { name: 'https://example.test/docs' })).toHaveAttribute('rel', 'noopener noreferrer')
  await panel.getByRole('combobox').click(); await page.getByRole('option', {name:'Выполнено',exact:true}).click()
  await expect(panel.getByRole('combobox')).toContainText('Выполнено')
  await expect(panel.getByRole('button', { name: /Удалить|Изменить задачу/ })).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
  await page.screenshot({ path: info.outputPath('shared-task.png'), fullPage: true })
})
test('owner invites by email and explicitly revokes access', async ({ page }, info) => {
  await installDashboardMocks(page)
  let invited = false, revoked = false
  await page.route('**/api/task-sharing/tasks/1/**', async route => {
    if (route.request().method() === 'POST') { expect(route.request().postDataJSON()).toEqual({ email: 'friend@example.test' }); invited = true; await route.fulfill({ status: 202 }); return }
    if (route.request().method() === 'DELETE') { revoked = true; await route.fulfill({ status: 204 }); return }
    await route.fulfill({ json: invited ? [{ ...invitation, email: 'friend@example.test', state: revoked ? 'REVOKED' : 'ACCEPTED' }] : [] })
  })
  await page.goto('/tasks/1')
  const panel = page.getByRole('region', { name: 'Участники задачи', exact: true })
  await panel.getByLabel('Email пользователя EvaGita').fill('friend@example.test')
  await panel.getByRole('button', { name: 'Отправить приглашение', exact: true }).click()
  await expect(panel.getByRole('status')).toContainText('Запрос сохранён')
  await panel.getByRole('button', { name: 'Исключить friend@example.test', exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Исключить участника', exact: true }).click()
  await expect(panel.getByRole('status')).toContainText('Доступ отозван')
  await expect(panel.getByRole('button', { name: 'Исключить friend@example.test', exact: true })).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
  await page.screenshot({ path: info.outputPath('task-participants.png'), fullPage: true })
})
test('creation includes participant addresses in the same API request', async ({ page }) => {
  await installDashboardMocks(page)
  await page.route('**/api/tasks', async route => {
    if (route.request().method() === 'POST') { expect(route.request().postDataJSON().participantEmails).toEqual(['one@example.test', 'two@example.test']); await route.fulfill({ status: 201, json: { id: 98 } }); return }
    await route.fallback()
  })
  await page.goto('/tasks')
  await page.getByRole('button', { name: '+ Новая задача', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Название', { exact: true }).fill('С участниками')
  await dialog.getByLabel('Email участников').fill('one@example.test, two@example.test')
  await dialog.getByRole('button', { name: 'Создать задачу', exact: true }).click()
  await expect(dialog).not.toBeVisible()
})
test('recipient sees load and conflict errors and can retry without a false success', async ({ page }) => {
  await installDashboardMocks(page)
  let fail = true
  await page.route('**/api/task-sharing/**', async route => {
    if (fail) { await route.fulfill({ status: 500, json: {} }); return }
    if (route.request().method() === 'PATCH') { await route.fulfill({ status: 409, json: {} }); return }
    await route.fulfill({ json: new URL(route.request().url()).pathname.endsWith('/invitations') ? [] : [shared] })
  })
  await page.goto('/tasks')
  const panel = page.getByRole('region', { name: 'Со мной поделились', exact: true })
  const summary = panel.locator('summary')
  await summary.focus(); await page.keyboard.press('Enter')
  await expect(panel.getByRole('alert')).toContainText('Не удалось загрузить')
  fail = false
  await panel.getByRole('button', { name: 'Обновить общие задачи' }).click()
  await panel.getByRole('combobox').click(); await page.getByRole('option', {name:'Выполнено',exact:true}).click()
  await expect(panel.getByRole('alert')).toContainText('Обнови список')
  await expect(panel.getByRole('combobox')).toContainText('К выполнению')
})

test('successful acceptance is not reported as failed when the following reload fails', async ({ page }) => {
  await installDashboardMocks(page)
  let accepted = false
  await page.route('**/api/task-sharing/**', async route => {
    if (new URL(route.request().url()).pathname.endsWith('/accept')) { accepted = true; await route.fulfill({ status: 204 }); return }
    if (accepted) { await route.fulfill({ status: 500, json: {} }); return }
    await route.fulfill({ json: new URL(route.request().url()).pathname.endsWith('/invitations') ? [invitation] : [] })
  })
  await page.goto('/tasks')
  const panel = page.getByRole('region', { name: 'Со мной поделились', exact: true })
  await panel.locator('summary').click()
  await panel.getByRole('button', { name: 'Принять приглашение', exact: true }).click()
  await expect(panel.getByRole('alert')).toContainText('Действие выполнено, но список не удалось обновить')
  await expect(panel.getByRole('button', { name: 'Обновить общие задачи' })).toBeEnabled()
})
