import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

test('top bar toggles two themes, persists immediately and stays within the viewport', async ({ page }, testInfo) => {
  await installDashboardMocks(page)
  await page.goto('/dashboard')
  const root = page.locator('html')
  const toggle = page.getByRole('switch', { name: 'Тёмная тема' })
  await expect(root).toHaveAttribute('data-theme', 'dark')
  await expect(toggle).toBeChecked()
  await page.screenshot({ path: testInfo.outputPath('dark.png'), fullPage: true })
  const darkBackground = await root.evaluate((el) => getComputedStyle(el).getPropertyValue('--color-bg'))
  await toggle.focus()
  await page.keyboard.press('Space')
  await expect(toggle).not.toBeChecked()
  await expect(root).toHaveAttribute('data-theme', 'light')
  expect(await page.evaluate(() => localStorage.getItem('evagita.theme.7'))).toBe('light')
  expect(await root.evaluate((el) => getComputedStyle(el).getPropertyValue('--color-bg'))).not.toBe(darkBackground)
  await page.screenshot({ path: testInfo.outputPath('light.png'), fullPage: true })
  expect(await root.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
  await page.getByRole('link', { name: 'Проекты', exact: true }).click()
  await expect(root).toHaveAttribute('data-theme', 'light')
  await page.reload()
  await expect(root).toHaveAttribute('data-theme', 'light')
  await toggle.click()
  await page.reload()
  await expect(root).toHaveAttribute('data-theme', 'dark')
})

for (const [oldTheme, expected] of [
  ['summer-evening', 'dark'], ['deep-night', 'dark'],
  ['moon-landscape', 'light'], ['new-day', 'light'],
  ['light', 'light'], ['dark', 'dark'],
]) {
  test(`migrates saved ${oldTheme} to ${expected}`, async ({ page }) => {
    await installDashboardMocks(page)
    await page.goto('/dashboard')
    await page.evaluate((theme) => localStorage.setItem('evagita.theme.7', theme), oldTheme)
    await page.reload()
    await expect(page.locator('html')).toHaveAttribute('data-theme', expected)
    expect(await page.evaluate(() => localStorage.getItem('evagita.theme.7'))).toBe(expected)
  })
}

test('old appearance links redirect to profile without a selection screen', async ({ page }) => {
  await installDashboardMocks(page)
  for (const path of ['/settings', '/settings/appearance']) {
    await page.goto(path)
    await expect(page).toHaveURL(/\/profile$/)
    await expect(page.getByRole('radio')).toHaveCount(0)
    await expect(page.getByRole('switch', { name: 'Тёмная тема' })).toBeVisible()
  }
})

test('theme preferences remain separate between accounts', async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/dashboard')
  await page.evaluate(() => localStorage.setItem('evagita.theme.8', 'light'))
  await page.route('**/api/auth/me', (route) => route.fulfill({ json: { id: 8, username: 'Другой', email: 'other@example.test' } }))
  await page.reload()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'light')
  expect(await page.evaluate(() => localStorage.getItem('evagita.theme.7'))).toBe('dark')
})
