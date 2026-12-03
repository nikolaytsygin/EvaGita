import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

test('project creation uses an accessible dialog, preserves cancelled drafts and saves real form values', async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/projects')
  await page.getByRole('button', { name: '+ Новый проект', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: 'Новый проект' })
  await dialog.getByLabel('Название', { exact: true }).fill('План релиза')
  page.once('dialog', (confirmation) => confirmation.dismiss())
  await page.keyboard.press('Escape')
  await expect(dialog).toBeVisible()
  await expect(dialog.getByLabel('Название', { exact: true })).toHaveValue('План релиза')
  await page.route('**/api/projects', async (route) => {
    expect(route.request().method()).toBe('POST')
    expect(route.request().postDataJSON().name).toBe('План релиза')
    await route.fulfill({ status: 201, json: { id: 3, name: 'План релиза' } })
  })
  await dialog.getByRole('button', { name: 'Создать проект', exact: true }).click()
  await expect(dialog).not.toBeVisible()
  await expect(page.getByRole('link', { name: 'План релиза', exact: true })).toBeVisible()
})


for (const path of ['/tasks/1', '/projects/1', '/settings/appearance', '/login', '/register', '/forgot-password', '/reset-password', '/verify-email']) {
  test(`approved layout ${path}`, async ({ page }, testInfo) => {
    await installDashboardMocks(page)
    if (path === '/login' || path === '/register') {
      await page.route('**/api/auth/me', (route) => route.fulfill({ status: 401, json: {} }))
    }
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await page.goto(path)
    await expect(page.locator('main')).toBeVisible()
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth > document.documentElement.clientWidth)
    expect(overflow).toBe(false)
    await page.screenshot({ path: testInfo.outputPath(`approved-${path.replaceAll('/', '-')}.png`), fullPage: true })
  })
}
