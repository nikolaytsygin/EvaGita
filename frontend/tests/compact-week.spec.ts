import { test, expect } from '@playwright/test'
import { dashboardFixture, installDashboardMocks, tasksFixture } from './dashboard.fixture'

for (const [width, height] of [[1366, 768], [1280, 800], [360, 800]]) {
  for (const theme of ['dark', 'light']) {
    test(`compact ${width}x${height} ${theme}: readable cards, colored priorities and no strip`, async ({ page }, testInfo) => {
      await installDashboardMocks(page)
      await page.setViewportSize({ width, height })
      await page.addInitScript(selected => localStorage.setItem('evagita.theme.7', selected), theme)
      const rows = Array.from({ length: 36 }, (_, i) => ({ ...tasksFixture[0], id: i + 1, title: i < 3 ? `Короткая задача ${i + 1}` : `Задача ${i + 1}: согласовать материалы и подготовить подробный план проекта`, priority: ['HIGH', 'MEDIUM', 'LOW'][i % 3], dueDate: i < 12 ? '2026-11-07' : i < 22 ? '2026-11-08' : '2026-11-10' }))
      await page.route('**/api/dashboard', route => route.fulfill({ json: { ...dashboardFixture, totalTasks: 36, inProgressTasks: 36, doneTasks: 0, overdueTasks: 0 } }))
      await page.route('**/api/tasks', route => route.fulfill({ json: rows }))
      await page.goto('/dashboard')
      await expect(page.locator('.week-task-card')).toHaveCount(36)
      await expect(page.getByRole('navigation', { name: 'Дни текущей недели' })).toHaveCount(0)
      const first = page.locator('[data-task-id="1"]')
      await page.evaluate(() => document.fonts.ready)
      expect((await first.boundingBox())!.height).toBeLessThanOrEqual(115)
      expect(await first.locator('h3').evaluate(e => parseFloat(getComputedStyle(e).fontSize))).toBeGreaterThanOrEqual(16)
      const colors = await Promise.all([1, 2, 3].map(id => page.locator(`[data-task-id="${id}"] .week-priority`).evaluate(e => getComputedStyle(e).color)))
      expect(colors).toEqual(theme === 'dark' ? ['rgb(228, 156, 156)', 'rgb(225, 199, 123)', 'rgb(131, 200, 164)'] : ['rgb(164, 63, 69)', 'rgb(128, 101, 20)', 'rgb(32, 114, 77)'])
      await expect(first.getByRole('link', { name: '#важное', exact: true })).toBeVisible()
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      if (width >= 900) {
        expect(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight)).toBe(true)
        const main = (await page.locator('.app-workspace > .app-content').boundingBox())!
        const aside = (await page.locator('.workspace-tools').boundingBox())!
        expect(main.width / aside.width).toBeCloseTo(4, 1)
      }
      await page.screenshot({ path: testInfo.outputPath('compact-week.png'), fullPage: true })
      await first.getByRole('button', { name: /Перенести задачу/ }).click()
      await expect(page.getByRole('dialog', { name: 'Перенести задачу', exact: true })).toBeVisible()
      await page.keyboard.press('Escape')
    })
  }
}
