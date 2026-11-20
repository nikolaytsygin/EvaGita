import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

for (const theme of ['deep-night', 'summer-evening', 'moon-landscape', 'new-day'] as const) {
  test(`dashboard ${theme}`, async ({ page }, testInfo) => {
    await installDashboardMocks(page)
    await page.addInitScript((selectedTheme) => { localStorage.setItem('evagita.theme.7', selectedTheme) }, theme)
    await page.goto('/dashboard')
    await expect(page.getByRole('region', { name: 'Список задач' }).getByRole('article').first()).toBeVisible()
    await page.screenshot({ path: testInfo.outputPath(`dashboard-${testInfo.project.name}-${theme}.png`), fullPage: true })
  })
}
