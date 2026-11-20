import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

test('previews four themes, saves explicitly and discards unsaved changes', async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/settings')
  const root = page.locator('html')
  const save = page.getByRole('button', { name: 'Сохранить' })
  await expect(page.getByRole('radio')).toHaveCount(4)
  await expect(root).toHaveAttribute('data-theme', 'summer-evening')
  await expect(save).toBeDisabled()

  const colors = new Set<string>()
  for (const [name, id] of [
    ['Глубокая ночь', 'deep-night'],
    ['Летний вечер', 'summer-evening'],
    ['Лунный пейзаж', 'moon-landscape'],
    ['Новый день', 'new-day'],
  ]) {
    await page.getByRole('radio', { name: new RegExp(name) }).check()
    await expect(root).toHaveAttribute('data-theme', id)
    colors.add(await root.evaluate((element) => getComputedStyle(element).getPropertyValue('--color-bg').trim()))
    expect(await root.evaluate((element) => element.scrollWidth)).toBe(await root.evaluate((element) => element.clientWidth))
  }
  expect(colors.size).toBe(4)
  await page.reload()
  await expect(root).toHaveAttribute('data-theme', 'summer-evening')

  await page.getByRole('radio', { name: /Лунный пейзаж/ }).check()
  await save.click()
  await expect(save).toBeDisabled()
  await page.reload()
  await expect(root).toHaveAttribute('data-theme', 'moon-landscape')

  await page.getByRole('radio', { name: /Новый день/ }).check()
  await page.getByRole('link', { name: 'Обзор', exact: true }).click()
  await expect(root).toHaveAttribute('data-theme', 'moon-landscape')
  await page.goBack()
  await expect(page.getByRole('radio', { name: /Лунный пейзаж/ })).toBeChecked()
})
