import { test, expect } from '@playwright/test'
import { dashboardFixture, installDashboardMocks, tasksFixture } from './dashboard.fixture'

for (const [width, height] of [[1366, 768], [1600, 1000], [1024, 900], [360, 800]]) {
  for (const theme of ['dark', 'light']) {
    test(`balanced ${width}x${height} ${theme}: equal fields and statistics, top create retained`, async ({ page }, testInfo) => {
      await installDashboardMocks(page)
      await page.setViewportSize({ width, height })
      await page.addInitScript(selected => localStorage.setItem('evagita.theme.7', selected), theme)
      const rows = Array.from({ length: 11 }, (_, i) => ({ ...tasksFixture[0], id: i + 1, title: `Задача ${i + 1}: согласовать материалы и подготовить план проекта`, dueDate: i === 0 ? '2026-11-06' : i < 5 ? '2026-11-07' : i < 7 ? '2026-11-08' : '2026-11-10' }))
      await page.route('**/api/dashboard', route => route.fulfill({ json: { ...dashboardFixture, totalTasks: 11, doneTasks: 0, inProgressTasks: 11, overdueTasks: 1 } }))
      await page.route('**/api/tasks', route => route.fulfill({ json: rows }))
      await page.goto('/dashboard')
      await expect(page.locator('.week-task-card')).toHaveCount(11)
      await expect(page.locator('.week-lane-add,.week-footer')).toHaveCount(0)
      await expect(page.getByText('Все задачи и приглашения', { exact: true })).toHaveCount(0)
      const create = page.getByRole('link', { name: '+ Новая задача', exact: true })
      await expect(create).toHaveCount(1)
      await expect(create).toHaveAttribute('href', '/tasks?create=1')
      const geometry = await page.evaluate(() => {
        const box = (e: Element) => { const r = e.getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height } }
        return { headers: [...document.querySelectorAll('.week-lane-head')].map(box), titles: [...document.querySelectorAll('.week-lane-head h2')].map(box), cards: [...document.querySelectorAll('.week-lane-list')].map(e => box(e.querySelector('.week-task-card')!)), stats: [...document.querySelectorAll('.week-metrics > div')].map(box) }
      })
      const spread = (values: number[]) => Math.max(...values) - Math.min(...values)
      expect(spread(geometry.stats.map(r => r.w))).toBeLessThan(1)
      expect(spread(geometry.stats.map(r => r.h))).toBeLessThan(1)
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      if (width >= 900) {
        expect(spread(geometry.headers.map(r => r.w))).toBeLessThan(1)
        expect(spread(geometry.headers.map(r => r.h))).toBeLessThan(1)
        expect(spread(geometry.cards.map(r => r.w))).toBeLessThan(1)
        expect(spread(geometry.cards.map(r => r.y))).toBeLessThan(1)
        expect(spread(geometry.titles.map(r => r.y))).toBeLessThan(1)
        const gaps = [0, 1].map(i => geometry.cards[i + 1].x - geometry.cards[i].x - geometry.cards[i].w)
        expect(spread(gaps)).toBeLessThan(1)
        geometry.headers.forEach((head, i) => expect(Math.abs(head.w - geometry.cards[i].w)).toBeLessThan(1))
        expect(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight)).toBe(true)
      }
      await page.evaluate(() => document.fonts.ready)
      await page.screenshot({ path: testInfo.outputPath('balanced-overview.png'), fullPage: true })
      await create.click()
      const editor = page.getByRole('dialog', { name: 'Создать задачу' })
      await expect(editor).toBeVisible()
      await expect(editor.getByLabel('Срок выполнения', { exact: true })).toContainText('Без срока')
      await page.keyboard.press('Escape')
    })
  }
}
