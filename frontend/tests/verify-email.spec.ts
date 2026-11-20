import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

for (const valid of [true, false]) {
  test(`confirmation link with ${valid ? 'valid' : 'invalid'} token`, async ({ page }) => {
    await installDashboardMocks(page)
    const token = 'x'.repeat(43)
    let requested = false
    await page.route('**/api/auth/verify-email', async (route) => {
      requested = true
      expect(route.request().postDataJSON()).toEqual({ token })
      await route.fulfill({ status: valid ? 204 : 400 })
    })
    await page.goto('/verify-email#' + token)
    expect(requested).toBe(false)
    await page.getByRole('button', { name: 'Подтвердить адрес' }).click()
    await expect(page).toHaveURL(/\/verify-email$/)
    await expect(page.getByRole(valid ? 'status' : 'alert')).toContainText(
      valid ? 'Адрес подтверждён' : 'Не удалось подтвердить адрес',
    )
    const widths = await page.evaluate(() => [document.documentElement.scrollWidth, window.innerWidth])
    expect(widths[0]).toBeLessThanOrEqual(widths[1])
  })
}
