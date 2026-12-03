import { test, expect } from '@playwright/test'
import { installDashboardMocks, tasksFixture } from './dashboard.fixture'
for (const mode of ['edit', 'create']) test(`${mode}: a single save preserves fields without retired tag requests`, async ({ page }) => {
  await installDashboardMocks(page)
  let task = { ...tasksFixture[0] }, writes = 0
  const retired: string[] = []
  page.on('request', r => { if (/\/tags(?:[/?]|$)/.test(r.url())) retired.push(r.url()) })
  await page.route('**/api/tasks/1', async route => { if (route.request().method() === 'PUT') { writes++; expect(route.request().postDataJSON().taskVersion).toBe(1); task = { ...task, ...route.request().postDataJSON(), taskVersion: 2 } }; await route.fulfill({ json: task }) })
  await page.route('**/api/tasks', async route => { if (route.request().method() === 'POST') { writes++; task = { ...task, ...route.request().postDataJSON() }; await route.fulfill({ status: 201, json: task }) } else await route.fulfill({ json: [task] }) })
  await page.goto(mode === 'edit' ? '/tasks/1' : '/tasks?create=1')
  if (mode === 'edit') await page.getByRole('button', { name: /Изменить задачу/ }).click()
  const dialog = page.getByRole('dialog'); await dialog.getByLabel('Название', { exact: true }).fill('Сохранить задачу без тегов')
  await dialog.getByRole('button', { name: mode === 'edit' ? 'Сохранить' : 'Создать задачу', exact: true }).click()
  await expect(dialog).not.toBeVisible(); expect(writes).toBe(1); expect(retired).toEqual([])
})
test('stale full-form save preserves draft and does not retry automatically', async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/tasks/1'); await page.getByRole('button', { name: /Изменить задачу/ }).click()
  let writes = 0
  await page.route('**/api/tasks/1', async route => { if (route.request().method() === 'PUT') { writes++; await route.fulfill({ status: 409, json: {} }) } else await route.fulfill({ json: tasksFixture[0] }) })
  const dialog = page.getByRole('dialog'); await dialog.getByLabel('Название', { exact: true }).fill('Несохранённый черновик'); await dialog.getByRole('button', { name: 'Сохранить', exact: true }).click()
  await expect(dialog.getByRole('alert')).toContainText('другом окне'); await expect(dialog.getByLabel('Название', { exact: true })).toHaveValue('Несохранённый черновик'); expect(writes).toBe(1)
})
