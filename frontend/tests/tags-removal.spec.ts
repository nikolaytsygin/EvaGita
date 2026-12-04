import { test, expect } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'
for (const width of [1440, 1366, 1024, 768, 360]) for (const theme of ['dark', 'light']) test(`no tags anywhere ${width} ${theme}`, async ({ page }, info) => {
  await installDashboardMocks(page); await page.setViewportSize({ width, height: 900 }); await page.addInitScript(t => localStorage.setItem('evagita.theme.7', t), theme)
  const retired: string[] = []
  page.on('request', request => { if (/\/api\/(?:tags(?:[/?]|$)|tasks\/\d+\/tags)/.test(request.url())) retired.push(request.url()) })
  for (const route of ['/dashboard', '/tasks', '/tasks/1', '/projects']) {
    await page.goto(route); await expect(page.locator('main')).toBeVisible(); await expect(page.getByRole('link', { name: 'Теги', exact: true })).toHaveCount(0)
    await expect(page.locator('.week-tags,.tag-selector')).toHaveCount(0)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    if (route === '/tasks' && width >= 1200) expect(await page.locator('form.compact-filters').evaluate(el => getComputedStyle(el).gridTemplateColumns.split(' ').length)).toBe(5)
  }
  await page.goto('/tasks/1'); await expect(page.locator('.detail-properties :is(.detail-value,.task-control)')).toHaveCount(4); await expect(page.getByRole('button', { name: 'Изменить: теги', exact: true })).toHaveCount(0)
  await page.screenshot({ path: info.outputPath('detail-without-tags.png'), fullPage: true })
  await page.getByRole('button', { name: /Изменить задачу/ }).click(); await expect(page.getByRole('dialog')).toBeVisible(); await expect(page.getByRole('dialog').getByRole('group', { name: 'Теги', exact: true })).toHaveCount(0); await page.keyboard.press('Escape')
  await page.goto('/tags'); await expect(page).toHaveURL(/\/dashboard$/)
  expect(retired).toEqual([])
})
