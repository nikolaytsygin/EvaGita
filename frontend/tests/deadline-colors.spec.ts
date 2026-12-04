import { chooseDate } from './task-control.helpers'
import { test, expect } from '@playwright/test'
import { dashboardFixture, installDashboardMocks, tasksFixture } from './dashboard.fixture'

test.beforeEach(async ({ page }) => { await installDashboardMocks(page) })
const dates = ['2026-12-30', '2026-12-31', '2027-01-01', '2027-01-02', '2027-01-03', '2027-01-04', null]
const kinds = ['urgent', 'urgent', 'soon', 'soon', 'later', 'later', 'neutral']
for (const theme of ['dark', 'light']) {
  test(`${theme}: calendar-day thresholds, neutral undated cards and restrained surfaces`, async ({ page }, testInfo) => {
    await page.emulateMedia({ reducedMotion: 'reduce' })
    const rows = Array.from({ length: 36 }, (_, i) => ({ ...tasksFixture[0], id: i + 1, title: `Задача ${i + 1}: согласовать материалы и подготовить план`, dueDate: dates[i % dates.length] }))
    await page.route('**/api/dashboard', route => route.fulfill({ json: { ...dashboardFixture, businessDate: '2026-12-31', totalTasks: 36, doneTasks: 0, inProgressTasks: 36, todoTasks: 0, overdueTasks: 6 } }))
    await page.route('**/api/tasks', route => route.fulfill({ json: rows }))
    await page.addInitScript(selected => localStorage.setItem('evagita.theme.7', selected), theme)
    await page.goto('/dashboard')
    await expect(page.locator('.week-task-card')).toHaveCount(36)
    for (let i = 0; i < 7; i++) await expect(page.locator(`[data-task-id="${i + 1}"]`)).toHaveAttribute('data-deadline', kinds[i])
    const styles = await page.locator('.week-task-card').evaluateAll(cards => cards.slice(0, 7).map(card => ({ opacity: getComputedStyle(card).opacity, title: getComputedStyle(card.querySelector('h3 a')!).color })))
    expect(styles.every(s => s.opacity === '1')).toBe(true)
    expect(new Set(styles.map(s => s.title)).size).toBe(1)
    await expect(page.getByLabel('Цвета сроков задач')).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    if (page.viewportSize()!.width >= 900) expect(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight)).toBe(true)
    await page.evaluate(() => document.fonts.ready)
    await page.screenshot({ path: testInfo.outputPath(`soft-deadlines-${theme}.png`), fullPage: true })
  })
}

test('moving or clearing the deadline recalculates the color after the server response', async ({ page }) => {
  let task = { ...tasksFixture[0], dueDate: '2026-11-10' as string | null }
  await page.route('**/api/tasks', route => route.fulfill({ json: [task] }))
  await page.route('**/api/tasks/1', route => {
    const data = route.request().postDataJSON()
    expect(data.taskVersion).toBe(task.taskVersion)
    task = { ...task, ...data, taskVersion: task.taskVersion + 1 }
    return route.fulfill({ json: task })
  })
  await page.goto('/dashboard')
  const card = page.locator('[data-task-id="1"]')
  await expect(card).toHaveAttribute('data-deadline', 'later')
  for (const [date, expected] of [['2026-11-08', 'soon'], ['2026-11-07', 'urgent'], ['', 'neutral']]) {
    await card.getByRole('button', { name: /Перенести задачу/ }).click()
    const dialog = page.getByRole('dialog', { name: 'Перенести задачу', exact: true })
    await chooseDate(page, dialog.getByLabel('Новый срок', { exact: true }), date)
    await dialog.getByRole('button', { name: 'Перенести', exact: true }).click()
    await expect(dialog).not.toBeVisible()
    await expect(card).toHaveAttribute('data-deadline', expected)
  }
})
