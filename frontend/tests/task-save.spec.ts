import { test, expect } from '@playwright/test'
import { installDashboardMocks, tasksFixture } from './dashboard.fixture'

test.beforeEach(async ({ page }) => { await installDashboardMocks(page) })

for (const mode of ['edit', 'create'] as const) {
  test(`${mode}: multiple tag changes are sequential and do not self-conflict`, async ({ page }) => {
    let task = { ...tasksFixture[0], tags: [{ id: 1, name: 'один' }], taskVersion: 1 }
    let inFlight = 0
    let maxInFlight = 0
    let conflicting = 0
    await page.route('**/api/tags', route => route.fulfill({ json: [{ id: 1, name: 'один' }, { id: 2, name: 'два' }, { id: 3, name: 'три' }] }))
    await page.route('**/api/tasks/1', route => {
      if (route.request().method() === 'PUT') {
        expect(route.request().postDataJSON().taskVersion).toBe(task.taskVersion)
        task = { ...task, ...route.request().postDataJSON(), taskVersion: task.taskVersion + 1 }
      }
      return route.fulfill({ json: task })
    })
    await page.route('**/api/tasks', route => {
      if (route.request().method() === 'POST') task = { ...task, ...route.request().postDataJSON(), tags: [] }
      return route.fulfill({ json: route.request().method() === 'POST' ? task : [task] })
    })
    await page.route('**/api/tasks/1/tags', route => route.fulfill({ json: task.tags }))
    await page.route('**/api/tasks/1/tags/*', async route => {
      inFlight++; maxInFlight = Math.max(maxInFlight, inFlight)
      await new Promise(resolve => setTimeout(resolve, 75))
      if (inFlight > 1) { conflicting++; inFlight--; await route.fulfill({ status: 409, json: {} }); return }
      const id = Number(route.request().url().split('/').at(-1))
      if (route.request().method() === 'DELETE') task.tags = task.tags.filter(t => t.id !== id)
      else task.tags.push({ id, name: id === 2 ? 'два' : 'три' })
      task.taskVersion++; inFlight--
      await route.fulfill({ status: 200 })
    })
    await page.goto(mode === 'edit' ? '/tasks/1' : '/tasks?create=1')
    if (mode === 'edit') await page.getByRole('button', { name: /Изменить задачу/ }).click()
    const editor = page.getByRole('dialog')
    await editor.getByLabel('Название', { exact: true }).fill('Сохранить с несколькими тегами')
    await editor.locator('.tag-selector summary').click()
    if (mode === 'edit') await editor.getByRole('checkbox', { name: 'один', exact: true }).uncheck()
    await editor.getByRole('checkbox', { name: 'два', exact: true }).check()
    await editor.getByRole('checkbox', { name: 'три', exact: true }).check()
    await editor.getByRole('button', { name: mode === 'edit' ? 'Сохранить' : 'Создать задачу', exact: true }).click()
    await expect(editor).not.toBeVisible()
    expect(maxInFlight).toBe(1)
    expect(conflicting).toBe(0)
    expect(task.tags.map(t => t.id).sort()).toEqual([2, 3])
    // Re-open with the version read after relation changes, then save again.
    await page.goto('/tasks/1')
    await page.getByRole('button', { name: /Изменить задачу/ }).click()
    await editor.getByLabel('Название', { exact: true }).fill('Повторное редактирование')
    await editor.getByRole('button', { name: 'Сохранить', exact: true }).click()
    await expect(editor).not.toBeVisible()
  })
}

for (const mode of ['edit', 'create'] as const) {
  test(`${mode}: partial tag failure resumes without a stale PUT or duplicate POST`, async ({ page }) => {
    let task = { ...tasksFixture[0], tags: [] as { id: number; name: string }[], taskVersion: 1 }
    let writes = 0
    let firstTagWrites = 0
    let fail = true
    await page.route('**/api/tags', route => route.fulfill({ json: [{ id: 1, name: 'один' }, { id: 2, name: 'два' }] }))
    await page.route('**/api/tasks/1', route => {
      if (route.request().method() === 'PUT') {
        writes++
        if (route.request().postDataJSON().taskVersion !== task.taskVersion) return route.fulfill({ status: 409, json: {} })
        task = { ...task, ...route.request().postDataJSON(), taskVersion: task.taskVersion + 1 }
      }
      return route.fulfill({ json: task })
    })
    await page.route('**/api/tasks', route => {
      if (route.request().method() === 'POST') { writes++; task = { ...task, ...route.request().postDataJSON() } }
      return route.fulfill({ json: route.request().method() === 'POST' ? task : [task] })
    })
    await page.route('**/api/tasks/1/tags', route => route.fulfill({ json: task.tags }))
    await page.route('**/api/tasks/1/tags/*', route => {
      const id = Number(route.request().url().split('/').at(-1))
      if (id === 2 && fail) return route.fulfill({ status: 409, json: {} })
      if (id === 1) firstTagWrites++
      task.tags.push({ id, name: id === 1 ? 'один' : 'два' }); task.taskVersion++
      return route.fulfill({ status: 200 })
    })
    await page.goto(mode === 'edit' ? '/tasks/1' : '/tasks?create=1')
    if (mode === 'edit') await page.getByRole('button', { name: /Изменить задачу/ }).click()
    const editor = page.getByRole('dialog')
    await editor.getByLabel('Название', { exact: true }).fill('Черновик сохранён один раз')
    await editor.locator('.tag-selector summary').click()
    await editor.getByRole('checkbox', { name: 'один', exact: true }).check()
    await editor.getByRole('checkbox', { name: 'два', exact: true }).check()
    await editor.getByRole('button', { name: mode === 'edit' ? 'Сохранить' : 'Создать задачу', exact: true }).click()
    await expect(editor.getByRole('alert')).toContainText('Основные поля задачи сохранены')
    await expect(editor.getByRole('button', { name: 'Загрузить актуальную версию' })).toHaveCount(0)
    expect(task.tags.map(t => t.id)).toEqual([1])
    fail = false
    await editor.getByRole('button', { name: 'Завершить сохранение', exact: true }).click()
    await expect(editor).not.toBeVisible()
    expect(writes).toBe(1)
    expect(firstTagWrites).toBe(1)
    expect(task.tags.map(t => t.id)).toEqual([1, 2])
  })
}
