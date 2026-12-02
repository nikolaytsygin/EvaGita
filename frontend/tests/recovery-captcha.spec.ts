import { test, expect } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

test.beforeEach(async ({ page }) => {
  await installDashboardMocks(page)
  await page.route('**/api/auth/me', route => route.fulfill({ status: 401 }))
  await page.addInitScript(() => {
    const api = {
      render(container: HTMLElement, options: { callback: (token: string) => void }) {
        const button = document.createElement('button')
        button.type = 'button'
        button.textContent = 'Пройти тестовую проверку'
        button.onclick = () => options.callback('fixture-captcha-token')
        container.append(button)
        return 1
      },
      reset() {},
    }
    Object.assign(window, { smartCaptcha: api })
  })
})

for (const outcome of ['accepted', 'invalid', 'unavailable'] as const) {
  test(`recovery CAPTCHA ${outcome}: challenge before email and retain address`, async ({ page }) => {
    let submissions = 0
    await page.route('**/api/auth/forgot-password', async route => {
      submissions++
      const body = route.request().postDataJSON()
      expect(body.email).toBe('captcha-fixture@example.invalid')
      if (!body.captchaToken) return route.fulfill({ status: 428, json: { code: 'CAPTCHA_REQUIRED' } })
      expect(body.captchaToken).toBe('fixture-captcha-token')
      return route.fulfill(outcome === 'accepted' ? { status: 202 } : {
        status: outcome === 'invalid' ? 400 : 503,
        json: { code: outcome === 'invalid' ? 'CAPTCHA_INVALID' : 'CAPTCHA_UNAVAILABLE' },
      })
    })
    await page.goto('/forgot-password')
    const email = page.getByLabel('Электронная почта')
    await email.fill('captcha-fixture@example.invalid')
    await page.getByRole('button', { name: 'Отправить ссылку' }).click()
    await expect(page.getByRole('alert')).toContainText('CAPTCHA')
    await expect(page.getByRole('status')).toHaveCount(0)
    await page.getByRole('button', { name: 'Отправить ссылку' }).click()
    expect(submissions).toBe(1)
    await page.getByRole('button', { name: 'Пройти тестовую проверку' }).click()
    await page.getByRole('button', { name: 'Отправить ссылку' }).click()
    if (outcome === 'accepted') {
      await expect(page.getByRole('status')).toContainText('Если аккаунт')
    } else {
      await expect(page.getByRole('alert')).toContainText(outcome === 'invalid' ? 'не пройдена' : 'временно недоступна')
      await expect(email).toHaveValue('captcha-fixture@example.invalid')
      await page.getByRole('button', { name: 'Отправить ссылку' }).click()
      await expect(page.getByRole('alert')).toContainText('Пройди проверку')
      expect(submissions).toBe(2)
    }
  })
}
