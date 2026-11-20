import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

const currentUser = {
  id: 7,
  username: 'Алексей',
  email: 'visual@example.test',
}

test.beforeEach(async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/profile')
  await expect(page.getByRole('heading', { name: 'Профиль и настройки' })).toBeVisible()
})

test('saves unchanged profile data without logging out', async ({ page }) => {
  let logoutCalls = 0

  await page.route('**/api/users/me', async (route) => {
    expect(route.request().method()).toBe('PUT')
    expect(route.request().postDataJSON()).toEqual({
      username: currentUser.username,
      email: currentUser.email,
    })

    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(currentUser),
    })
  })

  await page.route('**/api/auth/logout', async (route) => {
    logoutCalls += 1
    await route.fulfill({ status: 204 })
  })

  await page.getByRole('button', { name: 'Сохранить изменения' }).click()

  await expect(page.getByRole('status')).toContainText('Данные профиля сохранены.')
  await expect(page).toHaveURL(/\/profile$/)
  expect(logoutCalls).toBe(0)
})

test('logs out after username change and shows login notice', async ({ page }) => {
  let logoutCalls = 0

  await page.route('**/api/users/me', async (route) => {
    expect(route.request().method()).toBe('PUT')
    expect(route.request().postDataJSON()).toEqual({
      username: 'НовоеИмя',
      email: currentUser.email,
    })

    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ ...currentUser, username: 'НовоеИмя' }),
    })
  })

  await page.route('**/api/auth/logout', async (route) => {
    logoutCalls += 1
    await route.fulfill({ status: 204 })
  })

  await page.getByLabel('Имя пользователя').fill('НовоеИмя')
  await page.getByRole('button', { name: 'Сохранить изменения' }).click()

  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByRole('status')).toContainText(
    'Данные аккаунта изменены. Войди снова с новыми учётными данными.',
  )
  expect(logoutCalls).toBe(1)
})

test('rejects mismatched passwords without sending an API request', async ({ page }) => {
  let passwordRequests = 0

  await page.route('**/api/users/me/password', async (route) => {
    passwordRequests += 1
    await route.fulfill({ status: 204 })
  })

  await page.getByLabel('Текущий пароль').fill('current-password')
  await page.getByLabel('Новый пароль').fill('new-password-123')
  await page.getByLabel('Подтверждение нового пароля').fill('different-password-123')
  await page.getByRole('button', { name: 'Изменить пароль' }).click()

  await expect(page.getByRole('alert')).toContainText(
    'Новый пароль и подтверждение не совпадают.',
  )
  expect(passwordRequests).toBe(0)
  await expect(page).toHaveURL(/\/profile$/)
})

test('logs out after successful password change', async ({ page }) => {
  let logoutCalls = 0

  await page.route('**/api/users/me/password', async (route) => {
    expect(route.request().method()).toBe('PUT')
    expect(route.request().postDataJSON()).toEqual({
      currentPassword: 'current-password',
      newPassword: 'new-password-123',
    })
    await route.fulfill({ status: 204 })
  })

  await page.route('**/api/auth/logout', async (route) => {
    logoutCalls += 1
    await route.fulfill({ status: 204 })
  })

  await page.getByLabel('Текущий пароль').fill('current-password')
  await page.getByLabel('Новый пароль').fill('new-password-123')
  await page.getByLabel('Подтверждение нового пароля').fill('new-password-123')
  await page.getByRole('button', { name: 'Изменить пароль' }).click()

  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByRole('status')).toContainText(
    'Пароль изменён. Войди снова с новым паролем.',
  )
  expect(logoutCalls).toBe(1)
})

test('sends a pending address without replacing the main email', async ({ page }) => {
  const nextEmail = 'pending@example.test'
  await page.route('**/api/users/me/email-change', async (route) => {
    expect(route.request().postDataJSON()).toEqual({ email: nextEmail })
    await route.fulfill({ status: 204 })
  })
  await page.route('**/api/users/me', async (route) => {
    expect(route.request().postDataJSON().email).toBe(currentUser.email)
    await route.fulfill({ json: { ...currentUser, pendingEmail: nextEmail, emailVerified: false } })
  })
  await page.getByLabel('Электронная почта').fill(nextEmail)
  await page.getByRole('button', { name: 'Сохранить изменения' }).click()
  await expect(page.getByText(`Основной адрес: ${currentUser.email}. Не подтверждён.`)).toBeVisible()
  await expect(page.getByText(`Ожидает подтверждения: ${nextEmail}`)).toBeVisible()
})

test('can request verification for the current address', async ({ page }) => {
  await page.route('**/api/users/me/email-verification', async (route) => {
    expect(route.request().postData()).toBeNull()
    await route.fulfill({ status: 204 })
  })
  await page.getByRole('button', { name: 'Подтвердить текущий адрес' }).click()
  await expect(page.getByRole('status')).toContainText('Ссылка для подтверждения отправлена.')
})
