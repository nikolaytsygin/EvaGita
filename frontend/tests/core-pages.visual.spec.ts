import { expect, test } from '@playwright/test'
import { installDashboardMocks } from './dashboard.fixture'

const selectedProjects = new Set(['mobile', 'tablet1024', 'desktop'])
const pages = [
  { name: 'tasks', path: '/tasks', heading: 'Задачи' },
  { name: 'projects', path: '/projects', heading: 'Проекты' },
  { name: 'tags', path: '/tags', heading: 'Теги' },
  { name: 'notifications', path: '/notifications', heading: 'Уведомления' },
  { name: 'profile', path: '/profile', heading: 'Профиль и настройки' },
]

for (const pageDefinition of pages) {
  for (const theme of ['deep-night', 'summer-evening', 'moon-landscape', 'new-day'] as const) {
    test(`${pageDefinition.name} ${theme}`, async ({ page }, testInfo) => {
      test.skip(!selectedProjects.has(testInfo.project.name), 'Core page screenshots use 390, 1024 and 1440 reference sizes.')
      await installDashboardMocks(page)
      await page.addInitScript((selectedTheme) => { localStorage.setItem('evagita.theme.7', selectedTheme) }, theme)
      await page.goto(pageDefinition.path)
      const pageHeading = pageDefinition.name === 'profile'
        ? page.locator('.profile-page').getByRole('heading', { name: pageDefinition.heading, exact: true })
        : page.locator('main').getByRole('heading', { name: pageDefinition.heading, exact: true })
      await expect(pageHeading).toBeVisible()
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme)

      if (pageDefinition.name === 'profile') {
        await expect(page.getByLabel('Имя пользователя')).toHaveValue('Алексей')
        await expect(page.getByLabel('Электронная почта')).toHaveValue('visual@example.test')
        await expect(page.getByLabel('Текущий пароль')).toBeVisible()
        await expect(page.getByRole('button', { name: 'Сохранить изменения' })).toBeVisible()
        await expect(page.getByRole('button', { name: 'Изменить пароль' })).toBeVisible()
        await page.getByRole('button', { name: 'Меню аккаунта' }).click()
        await expect(page.getByRole('link', { name: 'Профиль' })).toHaveClass(/active/)
        await page.keyboard.press('Escape')
      }
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth > document.documentElement.clientWidth)
      expect(overflow).toBe(false)
      await page.screenshot({ path: testInfo.outputPath(`${pageDefinition.name}-${testInfo.project.name}-${theme}.png`), fullPage: true })
    })
  }
}
