import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

for (const theme of ['dark', 'light'] as const) {
  test(`dashboard ${theme}`, async ({ page }, testInfo) => {
    await installDashboardMocks(page)
    await page.addInitScript((selectedTheme) => { localStorage.setItem('evagita.theme.7', selectedTheme) }, theme)
    await page.goto('/dashboard')
    await expect(page.getByRole('heading', { name: 'Задачи на сегодня', exact: true })).toBeVisible()
    await page.screenshot({ path: testInfo.outputPath(`dashboard-${testInfo.project.name}-${theme}.png`), fullPage: true })
  })
}
