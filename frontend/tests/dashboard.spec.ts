import { chooseDate } from './task-control.helpers'
import { expect, test } from '@playwright/test'
import { installDashboardMocks, tasksFixture } from './dashboard.fixture'

test.beforeEach(async ({ page }) => {
  await installDashboardMocks(page)
  await page.goto('/tasks')
})

test('renders the workspace with only calendar and notes beside the task list', async ({ page }) => {
  const navigation = page.getByRole('navigation', { name: 'Основная навигация' })
  await expect(navigation).toBeVisible()
  await expect(page.locator('.app-sidebar')).toHaveCount(0)
  await page.getByRole('button', { name: 'Меню аккаунта' }).click()
  await expect(page.getByRole('banner').getByRole('link', { name: 'Профиль' })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('heading', { name: 'Задачи', exact: true })).toBeVisible()
  await expect(page.getByText('Всего задач')).toHaveCount(0)
  const tools = page.getByRole('complementary')
  await expect(tools.locator(':scope > section')).toHaveCount(2)
  await expect(tools.locator(':scope > section').first()).toHaveClass(/calendar-panel/)
  await expect(tools.getByLabel(/Календарь на ноябрь 2026/i)).toBeVisible()
  await tools.getByRole('button', { name: 'Следующий месяц' }).click()
  await expect(tools.getByLabel(/Календарь на декабрь 2026/i)).toBeVisible()
  await tools.getByLabel('Я сегодня').fill('Черновик на сегодня')
  await expect(tools.getByRole('status')).toHaveText('Есть несохранённые изменения')
  await navigation.getByRole('link', { name: 'Задачи' }).click()
  await expect(page).toHaveURL('/tasks')
  await expect(tools.getByLabel('Я сегодня')).toHaveValue('Черновик на сегодня')
  await expect(tools.getByLabel('Я завтра')).toBeVisible()
})

test('sorts, groups and shares the task limit across routes and reload', async ({ page }) => {
  const rows = Array.from({ length: 55 }, (_, index) => ({
    ...tasksFixture[0], id: index + 1, title: `Задача ${index + 1}`,
  }))
  await page.route('**/api/tasks', (route) => route.fulfill({ json: rows }))
  await page.reload()
  const list = page.getByRole('region', { name: 'Список задач' })
  const articles = list.getByRole('article')
  await expect(articles).toHaveCount(20)
  await expect(articles.first().getByRole('heading')).toHaveText('Задача 55')
  const height = (await list.boundingBox())!.height
  const limit = page.getByLabel('Количество задач')
  await limit.selectOption('all')
  await expect(articles).toHaveCount(55)
  expect((await list.boundingBox())!.height).toBe(height)
  expect(await list.evaluate((element) => element.scrollHeight > element.clientHeight)).toBe(true)
  await page.getByLabel('Группировка').selectOption('status')
  const group = list.locator('summary').first()
  await expect(group).toContainText('В работе')
  await group.click()
  await expect(articles.first()).not.toBeVisible()
  await limit.selectOption('10')
  await page.getByRole('link', { name: 'Задачи', exact: true }).click()
  await expect(limit).toHaveValue('10')
  await page.reload()
  await expect(limit).toHaveValue('10')
  await expect(articles).toHaveCount(10)
})

test('opens task editing on Tasks and restores focus after Escape', async ({ page }) => {
  const trigger = page.getByRole('button', { name: /Действия задачи/ }).first()
  await trigger.click()
  await page.getByRole('button', { name: 'Изменить', exact: true }).click()
  await expect(page.getByRole('dialog', { name: 'Редактирование задачи' })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(trigger).toBeFocused()
  await expect(page).toHaveURL('/tasks')
})

test('uses responsive workspace proportions without horizontal overflow', async ({ page }) => {
  const list = page.locator('.app-workspace > .app-content')
  const tools = page.locator('.workspace-tools')
  const content = (await list.boundingBox())!
  const aside = (await tools.boundingBox())!
  const width = page.viewportSize()!.width
  if (width < 900) {
    expect(aside.y).toBeGreaterThanOrEqual(content.y + content.height)
  } else {
    expect(aside.x).toBeGreaterThan(content.x)
    if (width >= 1200) expect(content.width / aside.width).toBeCloseTo(4, 1)
  }
  expect(await page.evaluate(() => document.documentElement.scrollWidth > document.documentElement.clientWidth)).toBe(false)
})

test('combines deadline range with a status filter and rejects inverted dates', async ({ page }) => {
  const filters = page.locator('.task-filters')
  await filters.getByRole('button', { name: 'Фильтры', exact: true }).click()
  await filters.getByRole('combobox', { name: 'Статус', exact: true }).click(); await page.getByRole('option',{name:'К выполнению',exact:true}).click()
  await chooseDate(page, page.getByLabel('Срок с', { exact: true }), '2026-11-01')
  const request = page.waitForRequest((request) => {
    const url = new URL(request.url())
    return url.pathname.endsWith('/api/tasks')
      && url.searchParams.get('status') === 'TODO'
      && url.searchParams.get('dueDateFrom') === '2026-11-01'
      && url.searchParams.get('dueDateTo') === '2026-11-10'
  })
  await chooseDate(page, page.getByLabel('Срок по', { exact: true }), '2026-11-10')
  await request
  await chooseDate(page, page.getByLabel('Срок с', { exact: true }), '2026-11-11')
  await expect(page.getByRole('alert')).toContainText('Начало диапазона срока')
  await expect(filters.getByRole('button', { name: 'Найти' })).toBeDisabled()
  await filters.getByRole('button', { name: 'Сбросить фильтры' }).click()
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('Без срока')
  await expect(page.getByLabel('Срок по', { exact: true })).toContainText('Без срока')
})

test('opens task and project details through protected routes', async ({ page }) => {
  await page.getByRole('region', { name: 'Список задач' })
    .getByRole('link', { name: 'Закрыть квартальный отчёт', exact: true }).click()
  await expect(page).toHaveURL('/tasks/1')
  await expect(page.getByRole('heading', { name: 'Закрыть квартальный отчёт' })).toBeVisible()
  await page.getByRole('button', { name: /Изменить задачу/ }).click()
  await expect(page.getByRole('dialog')).toBeVisible()
  await page.keyboard.press('Escape')
  await page.getByRole('link', { name: 'Проекты', exact: true }).click()
  await page.locator('main').getByRole('link', { name: 'EvaGita', exact: true }).click()
  await expect(page).toHaveURL('/projects/1')
  await expect(page.getByRole('heading', { name: /Задачи проекта/ })).toBeVisible()
  await page.getByRole('link', { name: 'К списку проектов' }).click()
  await expect(page).toHaveURL('/projects')
})

test('opens a notification target and reports a missing task', async ({ page }) => {
  await page.route('**/api/notifications', (route) => route.fulfill({ json: [{
    id: 42, taskId: 1, type: 'TASK_UPDATED', message: 'Задача обновлена',
    read: true, createdAt: '2026-11-07T08:00:00Z', updatedAt: '2026-11-07T08:00:00Z',
  }] }))
  await page.getByRole('navigation').getByRole('link', { name: /Уведомления/ }).click()
  await page.getByRole('link', { name: 'Открыть задачу' }).click()
  await expect(page.getByRole('heading', { name: 'Закрыть квартальный отчёт' })).toBeVisible()
  await page.route('**/api/tasks/1', (route) => route.fulfill({ status: 404, json: {} }))
  await page.reload()
  await expect(page.getByRole('alert')).toHaveText('Задача недоступна.')
})

test('edits a project in place and keeps the workspace within the viewport', async ({ page }) => {
  await page.goto('/projects/1')
  await expect(page.getByRole('heading', { name: 'EvaGita', exact: true })).toBeVisible()
  await page.route('**/api/projects/1', async (route) => {
    expect(route.request().method()).toBe('PUT')
    expect(route.request().postDataJSON()).toEqual({ name: 'Обновлённый проект', description: 'Рабочий проект' })
    await route.fulfill({ json: { id: 1, ...route.request().postDataJSON() } })
  })
  await page.getByRole('button', { name: 'Изменить проект' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Название проекта').fill('Обновлённый проект')
  await dialog.getByRole('button', { name: 'Сохранить' }).click()
  await expect(page.getByRole('heading', { name: 'Обновлённый проект' })).toBeVisible()
  await expect(page).toHaveURL('/projects/1')
  await expect(page.getByRole('complementary').getByLabel('Я завтра')).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
})

test('keeps the notes draft on a version conflict when a calendar day opens Tasks', async ({ page }) => {
  const tools = page.getByRole('complementary')
  await page.route('**/api/daily-notes', async (route) => {
    if (route.request().method() !== 'PUT') return route.fallback()
    expect(route.request().postDataJSON()).toMatchObject({ expectedVersion: 2, tomorrowNote: 'Новый план' })
    await route.fulfill({ status: 409, json: {} })
  })
  const tomorrow = tools.getByLabel('Я завтра')
  await tomorrow.fill('Новый план')
  await tools.getByRole('button', { name: 'Сохранить', exact: true }).click()
  await expect(tools.getByRole('alert')).toContainText('другой вкладке')
  await expect(tomorrow).toHaveValue('Новый план')
  await tools.getByRole('gridcell', { name: '2026-11-07, задач: 1', exact: true }).click()
  await expect(page).toHaveURL('/tasks?dueDateFrom=2026-11-07&dueDateTo=2026-11-07')
  await expect(tomorrow).toHaveValue('Новый план')
  await expect(page.locator('.calendar-day-tasks')).toHaveCount(0)
})


test('calendar dates open Tasks with an exact deadline filter, including history and reload', async ({ page }) => {
  const requests: string[] = []
  await page.route('**/api/tasks?**', async (route) => {
    const url = new URL(route.request().url())
    const from = url.searchParams.get('dueDateFrom')
    const to = url.searchParams.get('dueDateTo')
    requests.push(url.search)
    await route.fulfill({ json: tasksFixture.filter((task) => (!from || task.dueDate >= from) && (!to || task.dueDate <= to)) })
  })
  const calendar = page.locator('.calendar-panel')
  const list = page.getByRole('region', { name: 'Список задач' })
  await expect(page.locator('.calendar-day-tasks')).toHaveCount(0)
  await calendar.getByRole('gridcell', { name: '2026-11-07, задач: 1', exact: true }).click()
  await expect(page).toHaveURL('/tasks?dueDateFrom=2026-11-07&dueDateTo=2026-11-07')
  await expect(page.getByRole('heading', { name: 'Задачи', exact: true })).toBeVisible()
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('07.11.2026')
  await expect(page.getByLabel('Срок по', { exact: true })).toContainText('07.11.2026')
  await expect(list.getByRole('article')).toHaveCount(1)
  await expect(list.getByRole('link', { name: 'Закрыть квартальный отчёт', exact: true })).toBeVisible()
  expect(requests).toEqual(['?dueDateFrom=2026-11-07&dueDateTo=2026-11-07'])
  await page.reload()
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('07.11.2026')
  await expect(list.getByRole('article')).toHaveCount(1)
  await calendar.getByRole('gridcell', { name: '2026-11-10, задач: 1', exact: true }).click()
  await expect(page).toHaveURL('/tasks?dueDateFrom=2026-11-10&dueDateTo=2026-11-10')
  await expect(list.getByRole('link', { name: 'Подготовить встречу команды', exact: true })).toBeVisible()
  await page.goBack()
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('07.11.2026')
  await expect(list.getByRole('link', { name: 'Закрыть квартальный отчёт', exact: true })).toBeVisible()
  await page.goForward()
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('10.11.2026')
  await expect(list.getByRole('article')).toHaveCount(1)
})

test('calendar keyboard navigation includes completed tasks and dates without tasks', async ({ page }) => {
  await page.route('**/api/tasks?**', async (route) => {
    const date = new URL(route.request().url()).searchParams.get('dueDateFrom')
    await route.fulfill({ json: tasksFixture.filter((task) => task.dueDate === date) })
  })
  const calendar = page.locator('.calendar-panel')
  const completedDay = calendar.getByRole('gridcell', { name: '2026-11-05, задач: 1', exact: true })
  await completedDay.focus()
  await completedDay.press('Enter')
  const list = page.getByRole('region', { name: 'Список задач' })
  await expect(page).toHaveURL('/tasks?dueDateFrom=2026-11-05&dueDateTo=2026-11-05')
  await expect(list.getByRole('article')).toHaveCount(1)
  await expect(list.getByRole('link', { name: 'Обновить документацию', exact: true })).toBeVisible()
  await calendar.getByRole('gridcell', { name: '2026-11-08, задач: 0', exact: true }).click()
  await expect(page).toHaveURL('/tasks?dueDateFrom=2026-11-08&dueDateTo=2026-11-08')
  await expect(list.getByRole('article')).toHaveCount(0)
  await expect(list.getByText('Задач пока нет.')).toBeVisible()
  await expect(page.locator('.calendar-day-tasks')).toHaveCount(0)
})

test('clearing a calendar date removes it from the URL and reload does not restore it', async ({ page }) => {
  await page.goto('/tasks?dueDateFrom=2026-11-07&dueDateTo=2026-11-07')
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('07.11.2026')
  await page.getByRole('button', { name: 'Сбросить фильтр срока', exact: true }).click()
  await expect(page).toHaveURL('/tasks')
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('Без срока')
  await expect(page.getByLabel('Срок по', { exact: true })).toContainText('Без срока')
  await page.reload()
  await expect(page.getByLabel('Срок с', { exact: true })).toContainText('Без срока')
  await expect(page.getByLabel('Срок по', { exact: true })).toContainText('Без срока')
})
