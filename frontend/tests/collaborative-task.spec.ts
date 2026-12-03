import { test, expect } from '@playwright/test'
import { installDashboardMocks, tasksFixture } from './dashboard.fixture'
async function setup(page: import('@playwright/test').Page) {
  await installDashboardMocks(page)
  let task = { ...tasksFixture[0], videoConferenceUrl: 'https://example.test/meet', fileUrl: 'https://example.test/file' }
  let revoked = false
  const writes: { method: string; url: string; body: Record<string, unknown> | null }[] = []
  await page.route('**/api/tasks/1', async route => {
    if (route.request().method() === 'PUT') { const body = route.request().postDataJSON(); expect(body.taskVersion).toBe(task.taskVersion); task = { ...task, ...body, taskVersion: task.taskVersion + 1 }; writes.push({ method: 'PUT', url: route.request().url(), body }) }
    await route.fulfill({ json: task })
  })
  await page.route('**/api/tasks/1/tags**', async route => {
    const request = route.request(), path = new URL(request.url()).pathname
    if (request.method() !== 'GET') {
      writes.push({ method: request.method(), url: request.url(), body: null })
      const id = Number(path.split('/').pop()); task = { ...task, taskVersion: task.taskVersion + 1, tags: request.method() === 'POST' ? [...task.tags, { id, name: 'новый' }] : task.tags.filter(tag => tag.id !== id) }
      await route.fulfill({ status: 204 }); return
    }
    await route.fulfill({ json: task.tags })
  })
  await page.route('**/api/task-sharing/tasks/1/**', async route => {
    if (route.request().method() === 'DELETE') { revoked = true; writes.push({ method: 'DELETE', url: route.request().url(), body: null }); await route.fulfill({ status: 204 }); return }
    await route.fulfill({ json: revoked ? [] : [{ id: '00000000-0000-0000-0000-000000000001', email: 'friend@example.test', state: 'ACCEPTED' }] })
  })
  await page.goto('/tasks/1'); await expect(page.getByRole('button', { name: 'Исключить friend@example.test', exact: true })).toBeVisible()
  return writes
}
test('inline changes retain resource links and use the latest version for subsequent edits', async ({ page }) => {
  const writes = await setup(page)
  await page.getByRole('button', { name: 'Изменить: приоритет', exact: true }).click(); await page.getByRole('option', { name: 'Низкий', exact: true }).click()
  await expect(page.getByRole('status').filter({ hasText: 'Изменения сохранены' })).toBeVisible()
  await page.getByRole('button', { name: 'Изменить: срок', exact: true }).click(); await page.getByLabel('Новый срок').fill('2026-12-10'); await page.getByRole('button', { name: 'Применить', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Изменить: срок', exact: true })).toContainText('10.12.2026')
  await page.getByRole('button', { name: 'Изменить: проект', exact: true }).click(); await page.getByRole('button', { name: 'Без проекта', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Изменить: проект', exact: true })).toContainText('Без проекта')
  await page.getByRole('button', { name: 'Изменить: теги', exact: true }).click(); await page.getByRole('checkbox', { name: '#важное', exact: true }).uncheck(); await page.getByRole('button', { name: 'Применить теги' }).click()
  await expect(page.getByRole('button', { name: 'Изменить: теги', exact: true })).toContainText('Добавить теги')
  await page.getByRole('button', { name: 'Изменить: приоритет', exact: true }).click(); await page.getByRole('option', { name: 'Высокий', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Изменить: приоритет', exact: true })).toContainText('Высокий')
  expect(writes.filter(w => w.method === 'PUT')).toHaveLength(4)
  await expect(page.getByRole('link', { name: 'Подключиться ↗' })).toHaveAttribute('href', 'https://example.test/meet')
})
for (const notify of [true, false]) test(`revocation confirmation, cancellation and notify=${notify}`, async ({ page }) => {
  const writes = await setup(page)
  await page.getByRole('button', { name: 'Исключить friend@example.test', exact: true }).click()
  const modal = page.getByRole('dialog', { name: 'Исключить участника?' })
  await expect(modal.getByLabel('Отправить письмо участнику')).toBeChecked()
  await modal.getByRole('button', { name: 'Отмена', exact: true }).click(); expect(writes).toHaveLength(0)
  await page.getByRole('button', { name: 'Исключить friend@example.test', exact: true }).click()
  await modal.getByLabel('Отправить письмо участнику').setChecked(notify)
  await modal.getByRole('button', { name: 'Исключить участника', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Исключить friend@example.test', exact: true })).toHaveCount(0)
  expect(new URL(writes[0].url).searchParams.get('notify')).toBe(String(notify))
})
test('conflict keeps current card and requires explicit reload', async ({ page }) => {
  await setup(page)
  await page.route('**/api/tasks/1', async route => route.fulfill(route.request().method() === 'PUT' ? { status: 409, json: {} } : { json: { ...tasksFixture[0], priority: 'LOW', taskVersion: 8 } }))
  await page.getByRole('button', { name: 'Изменить: приоритет', exact: true }).click(); await page.getByRole('option', { name: 'Низкий', exact: true }).click()
  await expect(page.getByRole('alert')).toContainText('другом окне')
  await page.getByRole('button', { name: 'Обновить карточку', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Изменить: приоритет', exact: true })).toContainText('Низкий')
})
for (const size of [[1440, 900], [1366, 768], [360, 800]]) for (const theme of ['dark', 'light']) test(`collaborative ${size.join('x')} ${theme}`, async ({ page }, info) => {
  await page.setViewportSize({ width: size[0], height: size[1] }); await page.addInitScript(t => localStorage.setItem('evagita.theme.7', t), theme); await setup(page)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await page.screenshot({ path: info.outputPath('detail.png'), fullPage: true })
  await page.getByRole('button', { name: 'Исключить friend@example.test', exact: true }).click(); const box = await page.getByRole('dialog').boundingBox(); expect(Math.abs(box!.y + box!.height / 2 - size[1] / 2)).toBeLessThan(2)
  const check = await page.getByLabel('Отправить письмо участнику').boundingBox(); expect(check!.width).toBeLessThan(25)
  await page.screenshot({ path: info.outputPath('confirmation.png'), fullPage: false })
})
test('partial tag failure retries only remaining relations, never PUT', async ({ page }) => {
  const writes = await setup(page)
  let failures = 0
  await page.route('**/api/tasks/1/tags/1', async route => { if (!failures++) await route.fulfill({ status: 500, json: {} }); else await route.fallback() })
  await page.getByRole('button', { name: 'Изменить: теги', exact: true }).click(); await page.getByRole('checkbox', { name: '#важное', exact: true }).uncheck(); await page.getByRole('button', { name: 'Применить теги' }).click()
  await expect(page.getByRole('alert')).toContainText('Не все теги сохранены')
  await page.getByRole('button', { name: 'Применить теги' }).click()
  await expect(page.getByRole('button', { name: 'Изменить: теги', exact: true })).toContainText('Добавить теги')
  expect(writes.filter(w => w.method === 'PUT')).toHaveLength(0)
  expect(writes.filter(w => w.method === 'DELETE')).toHaveLength(1)
})
