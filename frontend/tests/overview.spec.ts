import { expect, test } from '@playwright/test'
import { dashboardFixture, installDashboardMocks, tasksFixture } from './dashboard.fixture'

test.beforeEach(async ({ page }) => { await installDashboardMocks(page) })

test('Week separates dates, overdue and undated tasks, and keeps Tasks tools on Tasks', async ({ page }) => {
  await page.route('**/api/tasks', route => route.fulfill({ json: [...tasksFixture, { ...tasksFixture[0], id: 8, title: 'На завтра', dueDate: '2026-11-08' }, { ...tasksFixture[0], id: 9, title: 'Без срока', dueDate: null }] }))
  await page.goto('/dashboard')
  await expect(page.getByRole('heading', { name: '7 ноября', exact: true })).toBeVisible()
  const today = page.getByRole('region', { name: 'Сегодня 2', exact: true })
  await expect(today.locator('.week-task-card')).toHaveCount(2)
  await expect(today.getByText('В том числе просроченных: 1')).toBeVisible()
  await expect(page.getByRole('region', { name: 'Завтра 1' }).getByRole('heading', { name: 'На завтра' })).toBeVisible()
  await expect(page.getByRole('region', { name: 'Позже 2' }).locator('.week-task-card')).toHaveCount(2)
  await expect(page.locator('.task-filters')).toHaveCount(0)
  await today.getByRole('link', { name: 'Закрыть квартальный отчёт', exact: true }).click()
  await expect(page).toHaveURL('/tasks/1')
})

test('card displays actual project, hashtag and accepted participants only', async ({ page }) => {
  await page.route('**/api/task-sharing/tasks/1/participants', route => route.fulfill({ json: [{ state: 'ACCEPTED' }] }))
  await page.route('**/api/task-sharing/tasks/2/participants', route => route.fulfill({ json: [{ state: 'REVOKED' }] }))
  await page.goto('/dashboard')
  const first = page.locator('[data-task-id="1"]')
  await expect(first.getByText('Общая', { exact: true })).toBeVisible()
  await expect(first.getByRole('link', { name: 'EvaGita', exact: true })).toHaveAttribute('href', '/projects/1')
  await expect(first.getByRole('link', { name: '#важное', exact: true })).toHaveAttribute('href', '/tasks?tagId=1')
  await expect(page.locator('[data-task-id="2"]').getByText('Личная', { exact: true })).toBeVisible()
})

test('metadata failure is unknown rather than personal, and can be retried', async ({ page }) => {
  let fail = true
  await page.route('**/api/task-sharing/tasks/1/participants', route => fail ? route.fulfill({ status: 503, json: {} }) : route.fulfill({ json: [{ state: 'PENDING' }] }))
  await page.goto('/dashboard')
  const card = page.locator('[data-task-id="1"]')
  await expect(card.getByText('Личная', { exact: true })).toHaveCount(0)
  await expect(card.getByRole('button', { name: 'Доступ: повторить' })).toBeVisible()
  fail = false
  await card.getByRole('button', { name: 'Доступ: повторить' }).click()
  await expect(card.getByText('Приглашение', { exact: true })).toBeVisible()
})

test('new-task link and sidebar calendar use existing editor and date filters', async ({ page }) => {
  await page.goto('/dashboard')
  await page.getByRole('link', { name: '+ Новая задача', exact: true }).click()
  const editor = page.getByRole('dialog', { name: 'Создать задачу' })
  await expect(editor.getByLabel('Срок выполнения', { exact: true })).toHaveValue('')
  await page.keyboard.press('Escape')
  await page.goto('/dashboard')
  await page.getByRole('gridcell', { name: /^2026-11-08,/ }).click()
  await expect(page).toHaveURL(/dueDateFrom=2026-11-08&dueDateTo=2026-11-08/)
})

test('empty state uses actual zero counts', async ({ page }) => {
  await page.route('**/api/dashboard', route => route.fulfill({ json: { ...dashboardFixture, totalTasks: 0, todoTasks: 0, inProgressTasks: 0, doneTasks: 0, overdueTasks: 0, taskPreview: [] } }))
  await page.route('**/api/tasks', route => route.fulfill({ json: [] }))
  await page.goto('/dashboard')
  await expect(page.getByText('На сегодня задач нет', { exact: true })).toBeVisible()
  await expect(page.locator('.week-task-card')).toHaveCount(0)
  await expect(page.getByRole('region', { name: 'Сводка задач' }).locator('strong')).toHaveText(['0', '0', '0', '0'])
})

test('summary error can be retried', async ({ page }) => {
  let failed = true
  await page.route('**/api/dashboard', route => failed ? route.fulfill({ status: 503, json: {} }) : route.fulfill({ json: dashboardFixture }))
  await page.goto('/dashboard')
  await expect(page.locator('.week-page').getByRole('alert')).toHaveText('Не удалось загрузить обзор.')
  failed = false
  await page.getByRole('button', { name: 'Повторить загрузку' }).click()
  await expect(page.locator('.week-board')).toBeVisible()
})

test('task failure does not invent an empty plan or hide aggregate data', async ({ page }) => {
  await page.route('**/api/tasks', route => route.fulfill({ status: 503, json: {} }))
  await page.goto('/dashboard')
  await expect(page.getByRole('alert')).toHaveText('Не удалось загрузить задачи.')
  await expect(page.getByText('На сегодня задач нет', { exact: true })).toHaveCount(0)
  await expect(page.getByRole('region', { name: 'Сводка задач' })).toBeVisible()
})

test('keyboard move submits version and preserves other fields and tags', async ({ page }) => {
  let changed = false
  await page.route('**/api/tasks', route => route.fulfill({ json: tasksFixture.map(t => t.id === 1 && changed ? { ...t, dueDate: '2026-11-08', taskVersion: 2 } : t) }))
  await page.route('**/api/tasks/1', route => {
    const request = route.request().postDataJSON()
    expect(request).toMatchObject({ title: tasksFixture[0].title, description: tasksFixture[0].description, dueDate: '2026-11-08', taskVersion: 1, projectId: 1, status: 'IN_PROGRESS', priority: 'HIGH' })
    expect(request.tags).toBeUndefined()
    changed = true
    return route.fulfill({ json: { ...tasksFixture[0], ...request, taskVersion: 2 } })
  })
  await page.goto('/dashboard')
  await page.getByRole('button', { name: `Перенести задачу «${tasksFixture[0].title}»` }).click()
  const dialog = page.getByRole('dialog', { name: 'Перенести задачу', exact: true })
  await dialog.getByLabel('Новый срок', { exact: true }).fill('2026-11-08')
  await dialog.getByRole('button', { name: 'Перенести', exact: true }).click()
  await expect(dialog).not.toBeVisible()
  await expect(page.getByRole('region', { name: 'Завтра 1' }).locator('[data-task-id="1"]')).toBeVisible()
})

test('version conflict keeps the dialog and never pretends move succeeded', async ({ page }) => {
  await page.route('**/api/tasks/1', route => route.fulfill({ status: 409, json: {} }))
  await page.goto('/dashboard')
  await page.getByRole('button', { name: `Перенести задачу «${tasksFixture[0].title}»` }).click()
  const dialog = page.getByRole('dialog', { name: 'Перенести задачу', exact: true })
  await dialog.getByLabel('Новый срок', { exact: true }).fill('2026-11-08')
  await dialog.getByRole('button', { name: 'Перенести', exact: true }).click()
  await expect(dialog.getByRole('alert')).toHaveText('Задача уже изменена. Обновите доску перед повторным переносом.')
  await expect(dialog).toBeVisible()
  await dialog.getByRole('button', { name: 'Отмена' }).click()
  await expect(page.locator('.week-notice')).toHaveCount(0)
})

test('sidebar calendar handles year boundaries using server date', async ({ page }) => {
  await page.route('**/api/dashboard', route => route.fulfill({ json: { ...dashboardFixture, businessDate: '2026-12-31' } }))
  await page.goto('/dashboard')
  await page.getByRole('button', { name: 'Следующий месяц', exact: true }).click()
  await page.getByRole('gridcell', { name: /^2027-01-01,/ }).click()
  await expect(page).toHaveURL(/dueDateFrom=2027-01-01&dueDateTo=2027-01-01/)
})

for (const theme of ['dark', 'light']) {
  test(`visual ${theme}: 36 tasks, metadata, accessible last card and exact desktop split`, async ({ page }, testInfo) => {
    const rows = Array.from({ length: 36 }, (_, i) => ({ ...tasksFixture[0], id: i + 1, title: `Задача ${i + 1}: согласовать материалы и подготовить подробный план проекта`, dueDate: i < 12 ? '2026-11-07' : i < 22 ? '2026-11-08' : '2026-11-10' }))
    await page.route('**/api/tasks', route => route.fulfill({ json: rows }))
    await page.route('**/api/task-sharing/tasks/*/participants', route => route.fulfill({ json: Number(route.request().url().split('/').at(-2)) % 2 ? [{ state: 'ACCEPTED' }] : [] }))
    await page.addInitScript(selected => localStorage.setItem('evagita.theme.7', selected), theme)
    await page.goto('/dashboard')
    await expect(page.locator('.week-task-card')).toHaveCount(36)
    await expect(page.locator('.week-access').getByText('Общая', { exact: true }).first()).toBeVisible()
    await page.evaluate(() => document.fonts.ready)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
    if (page.viewportSize()!.width >= 900) {
      const main = (await page.locator('.app-workspace > .app-content').boundingBox())!
      const aside = (await page.locator('.workspace-tools').boundingBox())!
      expect(main.width / aside.width).toBeCloseTo(4, 1)
      expect(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight)).toBe(true)
    }
    await page.screenshot({ path: testInfo.outputPath(`week-${theme}.png`), fullPage: true })
    await page.locator('[data-task-id="36"] a').first().scrollIntoViewIfNeeded()
    await expect(page.locator('[data-task-id="36"]')).toBeVisible()
  })
}


test('dragging to Tomorrow updates the deadline through the versioned API', async ({ page }) => {
  test.skip(page.viewportSize()!.width < 900, 'Native desktop drag is exercised on desktop; the move dialog covers touch/keyboard.')
  let moved = false
  await page.route('**/api/tasks/1', route => {
    expect(route.request().postDataJSON()).toMatchObject({ dueDate: '2026-11-08', taskVersion: 1 })
    moved = true
    return route.fulfill({ json: { ...tasksFixture[0], dueDate: '2026-11-08', taskVersion: 2 } })
  })
  await page.route('**/api/tasks', route => route.fulfill({ json: tasksFixture.map(t => moved && t.id === 1 ? { ...t, dueDate: '2026-11-08', taskVersion: 2 } : t) }))
  await page.goto('/dashboard')
  await page.locator('[data-task-id="1"]').dragTo(page.locator('.week-lane--tomorrow .week-lane-list'))
  await expect(page.locator('.week-lane--tomorrow [data-task-id="1"]')).toBeVisible()
})
