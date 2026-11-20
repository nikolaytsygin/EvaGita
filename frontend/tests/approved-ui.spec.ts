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

test('tag color palette supports keyboard selection and submits the selected HEX', async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/tags')
  await page.getByRole('button', { name: 'Новый тег', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Название тега').fill('Релиз')
  const swatch = dialog.getByRole('button', { name: 'Цвет #00A896', exact: true })
  await swatch.focus()
  await page.keyboard.press('Enter')
  await expect(swatch).toHaveAttribute('aria-pressed', 'true')
  await expect(dialog.getByLabel('Цвет HEX')).toHaveValue('#00A896')
  await page.route('**/api/tags', async (route) => {
    expect(route.request().postDataJSON()).toMatchObject({ name: 'Релиз', color: '#00A896' })
    await route.fulfill({ status: 201, json: { id: 3, name: 'Релиз', color: '#00A896' } })
  })
  await dialog.getByRole('button', { name: 'Сохранить', exact: true }).click()
  await expect(dialog).not.toBeVisible()
  await expect(page.getByRole('heading', { name: 'Релиз', exact: true })).toBeVisible()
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
