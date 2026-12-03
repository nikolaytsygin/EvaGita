import { expect, test } from '@playwright/test'
import { dashboardFixture, installDashboardMocks, tasksFixture } from './dashboard.fixture'

test.beforeEach(async ({ page }) => { await installDashboardMocks(page) })

test('Overview is a daily summary, Tasks keeps full-list tools', async ({ page }) => {
  await page.goto('/dashboard')
  await expect(page.getByRole('heading', { name: '7 ноября 2026', exact: true })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Задачи на сегодня' })).toBeVisible()
  await expect(page.getByRole('progressbar', { name: 'Доля завершённых задач' })).toHaveAttribute('aria-valuenow', '38')
  await expect(page.locator('.task-filters')).toHaveCount(0)
  await expect(page.getByRole('region', { name: 'Список задач' })).toHaveCount(0)
  await expect(page.getByLabel('Группировка')).toHaveCount(0)
  const focus = page.getByRole('region', { name: 'Задачи на сегодня' })
  await expect(focus.getByRole('link', { name: /Закрыть квартальный отчёт/ })).toHaveAttribute('href', '/tasks/1')
  await focus.getByRole('link', { name: 'Все задачи', exact: true }).click()
  await expect(page).toHaveURL(/\/tasks\?dueDateFrom=2026-11-07&dueDateTo=2026-11-07$/)
  await expect(page.locator('.task-filters')).toBeVisible()
})

test('create action opens existing task form and task links open detail', async ({ page }) => {
  await page.goto('/dashboard')
  await page.getByRole('link', { name: '+ Новая задача', exact: true }).click()
  await expect(page.getByRole('dialog', { name: 'Создать задачу' })).toBeVisible()
  await page.keyboard.press('Escape')
  await page.goto('/dashboard')
  await page.getByRole('link', { name: /Проверить просроченный договор/ }).click()
  await expect(page).toHaveURL('/tasks/2')
})

test('empty state uses actual zero counts with no fake productivity', async ({ page }) => {
  await page.route('**/api/dashboard', route => route.fulfill({ json: { ...dashboardFixture, totalTasks: 0, todoTasks: 0, inProgressTasks: 0, doneTasks: 0, overdueTasks: 0, taskPreview: [] } }))
  await page.route('**/api/tasks?**', route => route.fulfill({ json: [] }))
  await page.goto('/dashboard')
  await expect(page.getByRole('heading', { name: 'На сегодня задач нет' })).toBeVisible()
  await expect(page.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '0')
})

test('summary error can be retried', async ({ page }) => {
  let failed = true
  await page.route('**/api/dashboard', route => failed ? route.fulfill({ status: 503, json: {} }) : route.fulfill({ json: dashboardFixture }))
  await page.goto('/dashboard')
  await expect(page.locator('.overview-page').getByRole('alert')).toHaveText('Не удалось загрузить обзор.')
  failed = false
  await page.getByRole('button', { name: 'Повторить загрузку' }).click()
  await expect(page.getByRole('heading', { name: 'Задачи на сегодня' })).toBeVisible()
})

test('today error does not invent an empty plan or hide aggregate data', async ({ page }) => {
  await page.route('**/api/tasks?**', route => route.fulfill({ status: 503, json: {} }))
  await page.goto('/dashboard')
  await expect(page.getByRole('alert')).toHaveText('Не удалось загрузить задачи на сегодня.')
  await expect(page.getByRole('heading', { name: 'На сегодня задач нет' })).toHaveCount(0)
  await expect(page.getByRole('progressbar')).toBeVisible()
})

test('today uses server date and separates completed tasks from the open count', async ({ page }) => {
  await page.route('**/api/tasks?**', route => {
    const url = new URL(route.request().url())
    expect(url.searchParams.get('dueDateFrom')).toBe('2026-11-07')
    expect(url.searchParams.get('dueDateTo')).toBe('2026-11-07')
    return route.fulfill({ json: [...tasksFixture, { ...tasksFixture[0], id: 99, status: 'DONE' }] })
  })
  await page.goto('/dashboard')
  const focus = page.getByRole('region', { name: 'Задачи на сегодня' })
  await expect(focus.locator('.overview-task:not(.overview-task--done)')).toHaveCount(1)
  await expect(focus.locator('.overview-task--done')).toHaveCount(1)
  await expect(page.getByLabel('Открытых задач: 1')).toBeVisible()
})

for (const theme of ['dark', 'light']) {
  test(`visual ${theme}: distinct summary with no horizontal overflow`, async ({ page }, testInfo) => {
    await page.addInitScript(selected => localStorage.setItem('evagita.theme.7', selected), theme)
    await page.goto('/dashboard')
    await expect(page.getByRole('heading', { name: 'Задачи на сегодня' })).toBeVisible()
    await expect(page.locator('.overview-focus-list')).toBeVisible()
    await expect(page.getByRole('switch', { name: 'Тёмная тема' })).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
    await page.screenshot({ path: testInfo.outputPath(`overview-${theme}.png`), fullPage: true })
  })
}


test('approved layout has a server-date heading, no hero, and exact desktop 80/20 split', async ({ page }) => {
  await page.goto('/dashboard')
  await expect(page.getByRole('heading', { name: '7 ноября 2026', exact: true })).toBeVisible()
  await expect(page.locator('.overview-weekday')).toHaveText('суббота')
  await expect(page.locator('.overview-hero, .overview-eyebrow, .overview-ring')).toHaveCount(0)
  const progress = page.getByRole('progressbar')
  await expect(progress).toHaveAttribute('aria-valuenow', '38')
  expect((await progress.boundingBox())!.height).toBeLessThanOrEqual(6)
  if (page.viewportSize()!.width >= 900) {
    const main = (await page.locator('.app-workspace > .app-content').boundingBox())!
    const aside = (await page.locator('.workspace-tools').boundingBox())!
    expect(main.width / aside.width).toBeCloseTo(4, 1)
    expect(await page.locator('.workspace-tools').evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
  }
})

test('add task for today pre-fills the existing editor date', async ({ page }) => {
  await page.goto('/dashboard')
  await page.getByRole('link', { name: 'Добавить задачу на сегодня' }).click()
  const editor = page.getByRole('dialog', { name: 'Создать задачу' })
  await expect(editor).toBeVisible()
  await expect(editor.getByLabel('Срок выполнения', { exact: true })).toHaveValue('2026-11-07')
})
