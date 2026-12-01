import { test, expect } from '@playwright/test'
import { installDashboardMocks, tasksFixture, notificationsFixture } from './dashboard.fixture'

test.use({ locale: 'ru-RU' })

const rows = [
  { title: 'Подготовить план проекта', status: 'IN_PROGRESS', priority: 'HIGH', projectId: 1 },
  { title: 'Согласовать материалы', status: 'TODO', priority: 'MEDIUM', projectId: 1 },
  { title: 'Проверить риски', status: 'TODO', priority: 'MEDIUM', projectId: 2 },
  { title: 'Обновить дорожную карту', status: 'DONE', priority: 'LOW', projectId: 1 },
].map((row, index) => ({ ...tasksFixture[0], ...row, id: index + 1, dueDate: '2026-11-20',
  createdAt: `2026-11-20T${String(12 - index).padStart(2, '0')}:00:00`, description: 'Согласовать этапы и подготовить материалы.',
  tags: [{ id: 1, name: 'важное' }, { id: 2, name: 'планирование' }],
}))

test.beforeEach(async ({ page }) => {
  await installDashboardMocks(page)
  await page.addInitScript(() => localStorage.setItem('evagita.task-limit.7', '50'))
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.route('**/api/dashboard', (route) => route.fulfill({ json: { businessDate: '2026-11-20' } }))
  await page.route('**/api/tasks?**', (route) => route.fulfill({ json: rows }))
  await page.route('**/api/tasks/1', (route) => route.fulfill({ json: rows[0] }))
  await page.route('**/api/projects', (route) => route.fulfill({ json: [
    { id: 1, name: 'Запуск продукта', description: 'Подготовка к запуску и координация.' },
    { id: 2, name: 'Инфраструктура', description: 'Развитие технической базы и сервисов.' },
    { id: 3, name: 'Маркетинг', description: 'Продвижение и работа с аудиторией.' },
  ] }))
  await page.route('**/api/tags', (route) => route.fulfill({ json: [
    { id: 1, name: 'важное', color: '#EF646F', description: 'Ключевые задачи с высоким приоритетом.' },
    { id: 2, name: 'планирование', color: '#00BFA8', description: 'Планы и этапы работы.' },
    { id: 3, name: 'Личное', color: '#DFBD49', description: 'Личные дела и обязательства.' },
  ] }))
  await page.route('**/api/notifications', (route) => route.fulfill({ json: [
    { id: 1, type: 'TASK_OVERDUE', message: 'Задача «Проверить риски» просрочена.', read: false, createdAt: '2026-11-20T11:27:00Z' },
    { id: 2, type: 'TASK_CREATED', message: 'Создана задача «Согласовать материалы».', read: false, createdAt: '2026-11-20T08:04:00Z' },
    { id: 3, type: 'TASK_COMPLETED', message: 'Задача «Обновить дорожную карту» завершена.', read: true, createdAt: '2026-11-19T15:41:00Z' },
  ] }))
  await page.route('**/api/daily-notes' , (route) => route.fulfill({ json: {
    todayNote: 'Сосредоточиться на главном.', tomorrowNote: 'Продолжить работу над проектом.',
    businessDate: '2026-11-20', updatedAt: '2026-11-20T12:00:00', version: 1,
  } }))
  await page.route('**/api/calendar?**', (route) => route.fulfill({ json: {
    businessDate: '2026-11-20', from: '2026-11-01', to: '2026-11-30', tasks: rows,
  } }))
})

for (const [name, url] of [['tasks', '/tasks?dueDateFrom=2026-11-20&dueDateTo=2026-11-20'], ['detail', '/tasks/1'], ['projects', '/projects'], ['tags', '/tags'], ['notifications', '/notifications'], ['profile', '/profile']] as const) {
  test(`approved board ${name}`, async ({ page }, testInfo) => {
    if (name === 'tags') await page.route('**/api/tags', (route) => route.fulfill({ json: [
      { id: 1, name: 'Важное', color: '#EF646F', description: 'Ключевые задачи с высоким приоритетом.' },
      { id: 2, name: 'Работа', color: '#00BFA8', description: 'Рабочие задачи и проекты.' },
      { id: 3, name: 'Личное', color: '#DFBD49', description: 'Личные дела и обязательства.' },
    ] }))
    await page.goto(url)
    if (name !== 'profile') { await page.getByRole('grid').waitFor(); await page.getByLabel('Я сегодня').waitFor() }
    if (name === 'tasks') {
      const list = page.getByRole('region', { name: 'Список задач' })
      await expect(list.getByRole('article')).toHaveCount(4)
      if (page.viewportSize()!.width >= 1200) {
        const first = list.getByRole('article').first()
        const title = (await first.locator('.task-title-cell').boundingBox())!
        const status = (await first.locator('.status-badge').boundingBox())!
        const priority = (await first.locator('.priority-label').boundingBox())!
        const date = (await first.locator('.task-date').boundingBox())!
        expect(title.x).toBeLessThan(status.x); expect(status.x).toBeLessThan(priority.x); expect(priority.x).toBeLessThan(date.x)
        expect(Math.abs(status.y - priority.y)).toBeLessThan(10)
      }
    }
    if (name === 'detail') await page.getByRole('button', { name: /Изменить задачу/ }).click()
    if ((name === 'tasks' || name === 'detail') && page.viewportSize()!.width >= 1200) {
      expect(await page.evaluate(() => document.documentElement.scrollHeight <= window.innerHeight)).toBe(true)
    }
    if (name !== 'detail') {
      await page.getByRole('button', { name: 'Меню аккаунта' }).click()
      await expect(page.getByRole('link', { name: 'Профиль', exact: true })).toBeVisible()
    } else {
      expect(await page.getByRole('dialog').evaluate(el => el.matches(':modal'))).toBe(true)
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth > document.documentElement.clientWidth)).toBe(false)
    await page.screenshot({ path: testInfo.outputPath(`approved-${name}.png`), fullPage: true })
  })
}

test('compact filters and account actions are operable with the keyboard', async ({ page }) => {
  await page.goto('/tasks')
  await page.getByRole('button', { name: 'Меню аккаунта' }).focus()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('link', { name: 'Профиль', exact: true })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('button', { name: 'Меню аккаунта' })).toBeFocused()
  await page.getByRole('button', { name: 'Фильтры' }).click()
  await expect(page.getByLabel('Срок с', { exact: true })).toBeVisible()
  await page.getByLabel('Срок с', { exact: true }).fill('2026-11-20')
  await expect(page.getByRole('button', { name: 'Сбросить фильтр срока' })).toBeVisible()
})

test('modal task editor preserves a 409 draft and replaces it only after confirmation', async ({ page }) => {
  let current = { ...rows[0], taskVersion: 1 }
  let writes = 0
  await page.route('**/api/tasks/1/tags', (route) => route.fulfill({ json: current.tags }))
  await page.route('**/api/tasks/1', async (route) => {
    if (route.request().method() === 'PUT') {
      const data = route.request().postDataJSON()
      writes += 1
      if (writes === 1) {
        expect(data.taskVersion).toBe(1)
        expect(data.dueDate).toBe('2026-11-21')
        current = { ...current, title: 'Серверная версия', taskVersion: 2 }
        await route.fulfill({ status: 409, json: {} })
      } else {
        expect(data.taskVersion).toBe(2)
        current = { ...current, ...data, taskVersion: 3 }
        await route.fulfill({ json: current })
      }
    } else await route.fulfill({ json: current })
  })
  await page.goto('/tasks/1')
  await page.getByRole('button', { name: /Изменить задачу/ }).click()
  const editor = page.getByRole('dialog', { name: 'Редактирование задачи' })
  await expect(editor.getByLabel('Срок выполнения', { exact: true })).toHaveValue('2026-11-20')
  await editor.getByLabel('Срок выполнения', { exact: true }).fill('2026-11-21')
  await editor.getByLabel('Название', { exact: true }).fill('Мой несохранённый текст')
  await editor.getByLabel('Ссылка на видеоконференцию').fill('https://meet.example.org/draft')
  await editor.getByRole('button', { name: 'Сохранить', exact: true }).click()
  await expect(editor.getByRole('alert')).toContainText('Твой текст сохранён')
  await expect(editor.getByLabel('Название', { exact: true })).toHaveValue('Мой несохранённый текст')
  await expect(editor.getByLabel('Ссылка на видеоконференцию')).toHaveValue('https://meet.example.org/draft')
  page.once('dialog', (dialog) => dialog.dismiss())
  await editor.getByRole('button', { name: 'Загрузить актуальную версию', exact: true }).click()
  await expect(editor.getByLabel('Название', { exact: true })).toHaveValue('Мой несохранённый текст')
  await expect(editor.getByLabel('Ссылка на видеоконференцию')).toHaveValue('https://meet.example.org/draft')
  page.once('dialog', (dialog) => dialog.accept())
  await editor.getByRole('button', { name: 'Загрузить актуальную версию', exact: true }).click()
  await expect(editor.getByLabel('Название', { exact: true })).toHaveValue('Серверная версия')
  await editor.getByLabel('Название', { exact: true }).fill('Согласованный план')
  await editor.getByRole('button', { name: 'Сохранить', exact: true }).click()
  await expect(editor).not.toBeVisible()
  await expect(page.getByRole('heading', { name: 'Согласованный план', exact: true })).toBeVisible()
  await expect(page).toHaveURL('/tasks/1')
  expect(writes).toBe(2)
})

test('notification read indicator works with keyboard in the unread view', async ({ page }) => {
  await page.route('**/api/notifications', (route) => route.fulfill({ json: notificationsFixture }))
  await page.route('**/api/notifications/unread/count', (route) => route.fulfill({ json: 1 }))
  await page.route('**/api/notifications/1/read', (route) => {
    expect(route.request().method()).toBe('PATCH')
    return route.fulfill({ json: { id: 1, type: 'TASK_OVERDUE', message: 'Просрочена', read: true, createdAt: '2026-11-07T08:00:00Z' } })
  })
  await page.goto('/notifications')
  await page.getByRole('button', { name: /Непрочитанные/ }).click()
  const mark = page.getByRole('button', { name: 'Отметить прочитанным', exact: true })
  await mark.focus()
  await page.keyboard.press('Enter')
  await expect(page.getByText('Непрочитанных уведомлений нет.', { exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Отметить все как прочитанные' })).toBeDisabled()
})


test('project row exposes secondary actions through its overflow menu', async ({ page }) => {
  await page.goto('/projects')
  const row = page.getByRole('article').filter({ has: page.getByRole('heading', { name: 'Запуск продукта', exact: true }) })
  await expect(row.getByRole('button', { name: 'Удалить', exact: true })).toHaveCount(0)
  const actions = row.getByRole('button', { name: 'Действия проекта «Запуск продукта»', exact: true })
  await actions.click()
  await expect(row.getByRole('button', { name: 'Удалить', exact: true })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(actions).toBeFocused()
  await expect(row.getByRole('link', { name: 'Открыть', exact: true })).toBeVisible()
})

test('task list fits its scroll container and notes use the available sidebar height', async ({ page }) => {
  await page.goto('/dashboard')
  const list = page.getByRole('region', { name: 'Список задач' })
  await expect(list.getByRole('article')).toHaveCount(4)
  await expect(page.locator('.task-completion')).toHaveCount(0)
  const measurements = await list.evaluate(element => ({ width: element.clientWidth, scroll: element.scrollWidth,
    outside: Array.from(element.querySelectorAll('.task-row > *')).some(child => child.getBoundingClientRect().right > element.getBoundingClientRect().right + 1) }))
  expect(measurements.scroll).toBeLessThanOrEqual(measurements.width)
  expect(measurements.outside).toBe(false)
  if (page.viewportSize()!.width >= 900) {
    const unused = await page.locator('.daily-notes-panel').evaluate(element => {
      const fields = element.querySelector('.daily-notes-fields')!.getBoundingClientRect()
      const actions = element.querySelector('.daily-notes-actions')!.getBoundingClientRect()
      return actions.top - fields.bottom
    })
    expect(unused).toBeLessThanOrEqual(24)
  }
  await expect(page.getByLabel('Я сегодня')).toBeVisible()
  await expect(page.getByLabel('Я завтра')).toBeVisible()
})

test('new task modal stays centered and shows the chosen date with compact tags', async ({ page }, testInfo) => {
  await page.goto('/dashboard')
  await page.getByRole('button', { name: '+ Новая задача', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: 'Создать задачу', exact: true })
  await expect(dialog).toBeVisible()
  const date = dialog.getByLabel('Срок выполнения', { exact: true })
  await date.fill('2026-12-15')
  await expect(date).toHaveValue('2026-12-15')
  await date.focus()
  expect(await date.evaluate(el => getComputedStyle(el).color)).not.toBe('rgba(0, 0, 0, 0)')
  const titleField = (await dialog.getByLabel('Название', { exact: true }).boundingBox())!
  const tagSelector = (await dialog.locator('.tag-selector summary').boundingBox())!
  expect(Math.abs(titleField.x - tagSelector.x)).toBeLessThanOrEqual(1)
  await dialog.locator('.tag-selector summary').click()
  const tags = dialog.locator('.tag-checkbox')
  await expect(tags).toHaveCount(3)
  const first = (await tags.nth(0).boundingBox())!
  const second = (await tags.nth(1).boundingBox())!
  expect(second.y - first.y).toBeLessThanOrEqual(36)
  await tags.nth(0).click()
  await expect(tags.nth(0).getByRole('checkbox')).toBeChecked()
  const box = (await dialog.boundingBox())!
  const viewport = page.viewportSize()!
  expect(Math.abs(box.y + box.height / 2 - viewport.height / 2)).toBeLessThanOrEqual(2)
  expect(Math.abs(box.x + box.width / 2 - viewport.width / 2)).toBeLessThanOrEqual(2)
  expect(box.y).toBeGreaterThanOrEqual(0)
  expect(box.y + box.height).toBeLessThanOrEqual(viewport.height)
  await page.screenshot({ path: testInfo.outputPath('new-task-dialog.png'), fullPage: true })
})


for (const route of ['/dashboard', '/tasks', '/tasks/1']) {
  for (const mode of route === '/tasks/1' ? ['edit'] : ['create', 'edit']) {
    test(`consistent ${mode} modal on ${route}`, async ({ page }) => {
      await page.goto(route)
      const opener = mode === 'create' ? page.getByRole('button', { name: '+ Новая задача', exact: true })
        : route === '/tasks/1' ? page.getByRole('button', { name: /Изменить задачу/ })
        : page.locator('.task-row').first().getByRole('button', { name: /Действия задачи/ })
      await opener.click()
      if (mode === 'edit' && route !== '/tasks/1') await page.getByRole('button', { name: 'Изменить', exact: true }).click()
      const editor = page.getByRole('dialog', { name: mode === 'create' ? 'Создать задачу' : 'Редактирование задачи', exact: true })
      await expect(editor).toBeVisible()
      expect(await editor.evaluate(el => el.matches(':modal'))).toBe(true)
      await expect(editor.getByLabel('Название', { exact: true })).toBeFocused()
      const box = (await editor.boundingBox())!, viewport = page.viewportSize()!
      expect(Math.abs(box.x + box.width / 2 - viewport.width / 2)).toBeLessThanOrEqual(2)
      expect(Math.abs(box.y + box.height / 2 - viewport.height / 2)).toBeLessThanOrEqual(2)
      await editor.getByRole('button', { name: 'Отмена', exact: true }).focus()
      await page.keyboard.press('Tab')
      expect(await editor.evaluate(el => el.contains(document.activeElement))).toBe(true)
      await editor.getByLabel('Название', { exact: true }).fill('Несохранённый черновик')
      page.once('dialog', dialog => dialog.dismiss())
      await page.keyboard.press('Escape')
      await expect(editor).toBeVisible()
      await expect(editor.getByLabel('Название', { exact: true })).toHaveValue('Несохранённый черновик')
      page.once('dialog', dialog => dialog.accept())
      await page.keyboard.press('Escape')
      await expect(editor).not.toBeVisible()
      await expect(page).toHaveURL(route)
      await expect(opener).toBeFocused()
    })
  }
}


test('expanded form persists resource links and renders safe text links after save and reload', async ({ page }) => {
  let saved = { ...rows[0], id: 77, tags: [], taskVersion: 0, videoConferenceUrl: '', fileUrl: '' }
  await page.route('**/api/tasks', async route => {
    if (route.request().method() !== 'POST') return route.fallback()
    const request = route.request().postDataJSON()
    expect(request.videoConferenceUrl).toBe('https://meet.example.org/room?key=a%20b')
    expect(request.fileUrl).toBe('https://files.example.org/doc#page=2')
    saved = { ...saved, ...request }
    await route.fulfill({ status: 201, json: saved })
  })
  await page.route('**/api/tasks/77', async route => {
    if (route.request().method() === 'PUT') {
      const request = route.request().postDataJSON()
      expect(request.fileUrl).toBe('')
      expect(request.taskVersion).toBe(0)
      saved = { ...saved, ...request, taskVersion: 1 }
    }
    await route.fulfill({ json: saved })
  })
  await page.goto('/dashboard')
  await page.getByRole('button', { name: '+ Новая задача', exact: true }).click()
  const editor = page.getByRole('dialog')
  await editor.getByLabel('Название', { exact: true }).fill('План https://plan.example.org/roadmap')
  await editor.getByLabel('Описание', { exact: true }).fill('Материалы: https://docs.example.org/guide. И www.example.org')
  await editor.getByLabel('Ссылка на видеоконференцию').fill('https://meet.example.org/room?key=a%20b')
  await editor.getByLabel('Ссылка на файл', { exact: true }).fill('https://files.example.org/doc#page=2')
  await editor.getByRole('button', { name: 'Создать задачу', exact: true }).click()
  await expect(editor).not.toBeVisible()
  await page.goto('/tasks/77')
  await expect(page.getByRole('link', { name: 'Подключиться к встрече' })).toHaveAttribute('href', saved.videoConferenceUrl)
  await expect(page.getByRole('link', { name: 'Открыть файл в хранилище' })).toHaveAttribute('href', saved.fileUrl)
  const textLink = page.getByRole('link', { name: 'https://docs.example.org/guide', exact: true })
  await expect(textLink).toHaveAttribute('target', '_blank')
  await expect(textLink).toHaveAttribute('rel', 'noopener noreferrer')
  await expect(page.getByRole('heading', { level: 1 }).getByRole('link')).toHaveAttribute('href', 'https://plan.example.org/roadmap')
  await page.reload()
  await page.getByRole('button', { name: /Изменить задачу/ }).click()
  await expect(editor.getByLabel('Ссылка на видеоконференцию')).toHaveValue(saved.videoConferenceUrl)
  await editor.getByLabel('Ссылка на файл', { exact: true }).fill('')
  await editor.getByRole('button', { name: 'Сохранить', exact: true }).click()
  await expect(page.getByRole('link', { name: 'Открыть файл в хранилище' })).toHaveCount(0)
})

test('task text is escaped and unsafe resource protocols cannot be submitted', async ({ page }) => {
  await page.route('**/api/tasks/1', route => route.fulfill({ json: { ...rows[0],
    description: '<img src=x onerror=alert(1)> javascript:alert(1) data:text/html,test https://safe.example.org/path_(part). https://huge.example.org/' + ')'.repeat(5000),
    videoConferenceUrl: 'javascript:alert(1)', fileUrl: 'https://user:pass@example.org/file',
  } }))
  await page.goto('/tasks/1')
  await expect(page.locator('.task-record img, .task-record script')).toHaveCount(0)
  await expect(page.locator('.task-record a[href^="javascript:"], .task-record a[href^="data:"]')).toHaveCount(0)
  await expect(page.getByRole('link', { name: 'Подключиться к встрече' })).toHaveCount(0)
  await expect(page.locator('.task-record a[href*="huge.example.org"]')).toHaveCount(0)
  await expect(page.getByRole('link', { name: 'https://safe.example.org/path_(part)', exact: true })).toBeVisible()
  await page.goto('/tasks')
  await page.getByRole('button', { name: '+ Новая задача', exact: true }).click()
  const editor = page.getByRole('dialog')
  await editor.getByLabel('Название', { exact: true }).fill('Проверка ссылки')
  const file = editor.getByLabel('Ссылка на файл', { exact: true })
  await file.fill('javascript:alert(1)')
  expect(await file.evaluate(el => (el as HTMLInputElement).checkValidity())).toBe(false)
  await editor.getByRole('button', { name: 'Создать задачу', exact: true }).click()
  await expect(editor).toBeVisible()
  page.once('dialog', dialog => dialog.accept())
  await editor.getByRole('button', { name: 'Отмена', exact: true }).click()
  await page.getByRole('button', { name: '+ Новая задача', exact: true }).click()
  expect(await file.evaluate(el => (el as HTMLInputElement).checkValidity())).toBe(true)
})
