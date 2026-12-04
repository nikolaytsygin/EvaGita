import { test, expect } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'
for (const width of [1440, 1366, 1024, 360]) for (const theme of ['dark', 'light']) test(`property row ${width} ${theme}`, async ({ page }, info) => {
  await page.setViewportSize({ width, height: 900 })
  await page.addInitScript(t => localStorage.setItem('evagita.theme.7', t), theme)
  await installDashboardMocks(page)
  await page.goto('/tasks/1')
  const row = page.getByRole('definition').filter({ has: page.locator('.detail-value,.task-control') })
  await expect(page.locator('.detail-properties :is(.detail-value,.task-control)')).toHaveCount(4)
  expect(await row.count()).toBe(4)
  const boxes = await page.locator('.detail-properties :is(.detail-value,.task-control)').evaluateAll(elements => elements.map(e => { const r = e.getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height } }))
  const spread = (values: number[]) => Math.max(...values) - Math.min(...values)
  expect(spread(boxes.map(r => r.w))).toBeLessThan(1); expect(spread(boxes.map(r => r.h))).toBeLessThan(1)
  if (width >= 900) {
    expect(spread(boxes.map(r => r.y))).toBeLessThan(1)
    expect(spread(boxes.slice(1).map((r, i) => r.x - boxes[i].x - boxes[i].w))).toBeLessThan(1)
  }
  await page.screenshot({ path: info.outputPath('property-row.png'), fullPage: true })
  for (const name of ['статус', 'срок', 'приоритет', 'проект']) {
    await page.getByRole(name === 'срок' ? 'button' : 'combobox', { name: `Изменить: ${name}`, exact: true }).click()
    const picker = page.locator(name === 'срок' ? '.detail-picker' : '.task-control-popover:popover-open'); await expect(picker).toBeVisible()
    const box = await picker.boundingBox(); expect(box!.x).toBeGreaterThanOrEqual(0); expect(box!.x + box!.width).toBeLessThanOrEqual(width)
    await page.keyboard.press('Escape')
  }
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
})
