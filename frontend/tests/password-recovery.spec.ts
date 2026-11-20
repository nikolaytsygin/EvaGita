import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

async function openRecovery(page: import('@playwright/test').Page) {
  await installDashboardMocks(page)
  await page.route('**/api/auth/me', (route) => route.fulfill({ status: 401 }))
  await page.goto('/login')
  await page.getByRole('link', { name: 'Забыли пароль?' }).click()
  await expect(page).toHaveURL('/forgot-password')
  await expect(page.getByRole('heading', { name: 'Восстановление доступа' })).toBeVisible()
  return page.getByLabel('Электронная почта')
}

for (const method of ['click', 'Enter'] as const) {
  test(`requests recovery from login and shows a neutral response via ${method}`, async ({ page }) => {
    const email = await openRecovery(page)
    const address = method === 'click' ? 'fixture@example.invalid' : 'unknown@example.invalid'
    const submit = page.getByRole('button', { name: 'Отправить ссылку' })
    let requests = 0
    let releaseResponse!: () => void
    const responseGate = new Promise<void>((resolve) => { releaseResponse = resolve })
    await page.route('**/api/auth/forgot-password', async (route) => {
      requests++
      await responseGate
      await route.fulfill({ status: 202 })
    })
    await email.fill(address)
    await expect(email).toHaveValue(address)
    await expect(submit).toBeEnabled()
    const posted = page.waitForRequest((request) =>
      request.url().endsWith('/api/auth/forgot-password') && request.method() === 'POST')
    try {
      if (method === 'click') await submit.click()
      else await email.press('Enter')
      const request = await posted
      expect(request.postDataJSON()).toEqual({ email: address })
      expect(request.headers()['x-xsrf-token']).toBe('visual-test-csrf-token')
      await expect(page.getByRole('button', { name: 'Подожди…' })).toBeDisabled()
      await email.press('Enter')
    } finally {
      releaseResponse()
    }
    await expect(page.getByRole('status')).toHaveText(
      'Если аккаунт с таким подтверждённым адресом существует, инструкции будут отправлены на электронную почту.',
    )
    expect(requests).toBe(1)
  })
}

test('does not submit empty or invalid recovery email', async ({ page }) => {
  const email = await openRecovery(page)
  let requests = 0
  await page.route('**/api/auth/forgot-password', async (route) => {
    requests++
    await route.fulfill({ status: 202 })
  })
  const submit = page.getByRole('button', { name: 'Отправить ссылку' })
  await submit.click()
  expect(await email.evaluate((input: HTMLInputElement) => input.validity.valueMissing)).toBe(true)
  await email.fill('invalid')
  await expect(email).toHaveValue('invalid')
  await email.press('Enter')
  expect(await email.evaluate((input: HTMLInputElement) => input.validity.typeMismatch)).toBe(true)
  await expect(page.getByRole('status')).toHaveCount(0)
  expect(requests).toBe(0)
})

for (const status of [204, 400]) {
  test(`recovery link with API status ${status}`, async ({ page }) => {
    await installDashboardMocks(page)
    const token = 'r'.repeat(43)
    await page.route('**/api/auth/reset-password', async (route) => {
      expect(route.request().postDataJSON()).toEqual({ token, password: 'new secret', confirmation: 'new secret' })
      await route.fulfill({ status })
    })
    await page.goto('/reset-password#' + token)
    await expect(page).toHaveURL(/\/reset-password$/)
    await page.getByLabel('Новый пароль', { exact: true }).fill('new secret')
    await page.getByLabel('Повтори пароль').fill('new secret')
    await page.getByRole('button', { name: 'Изменить пароль' }).click()
    await expect(page.getByRole(status === 204 ? 'status' : 'alert')).toContainText(
      status === 204 ? 'Пароль изменён' : 'недействительна или устарела',
    )
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  })
}
