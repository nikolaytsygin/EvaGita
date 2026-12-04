import { test, expect, type Page } from '@playwright/test'
import { installDashboardMocks, tasksFixture } from './dashboard.fixture'
async function setup(page: Page) {
  await installDashboardMocks(page)
  let task = { ...tasksFixture[0], videoConferenceUrl: 'https://meet.example.test/room', fileUrl: 'https://files.example.test/plan' }
  const writes: Record<string, unknown>[] = []
  await page.route('**/api/tasks/1', async route => {
    if (route.request().method() === 'PUT') {
      const body = route.request().postDataJSON(); expect(body.taskVersion).toBe(task.taskVersion)
      writes.push(body); task = { ...task, ...body, taskVersion: task.taskVersion + 1 }
    }
    await route.fulfill({ json: task })
  })
  await page.route('**/api/task-sharing/tasks/1/participants', route => route.fulfill({ json: [] }))
  await page.goto('/tasks/1'); await expect(page.locator('.collaborative-record')).toBeVisible()
  return writes
}
for (const name of ['статус', 'срок', 'приоритет', 'проект']) test(`dismiss ${name} outside, Escape and focus; inside clicks stay open`, async ({ page }) => {
  const writes = await setup(page)
  const trigger = page.getByRole(name === 'срок' ? 'button' : 'combobox', { name: `Изменить: ${name}`, exact: true }); const popup = page.locator(name === 'срок' ? '.detail-picker' : '.task-control-popover:popover-open')
  await trigger.click(); await expect(popup).toBeVisible(); await popup.click({ position: { x: 4, y: 4 } }); await expect(popup).toBeVisible()
  await page.getByRole('heading', { level: 1 }).click(); await expect(popup).toHaveCount(0)
  await trigger.click(); await page.keyboard.press('Escape'); await expect(popup).toHaveCount(0); await expect(trigger).toBeFocused()
  await trigger.click(); await page.getByRole('button', { name: 'Изменить: описание', exact: true }).focus(); await expect(popup).toHaveCount(0)
  expect(writes).toHaveLength(0)
})
test('description saves once, keeps line breaks and links, then cancel discards only the draft', async ({ page }) => {
  const writes = await setup(page)
  await page.getByRole('button', { name: 'Изменить: описание', exact: true }).click()
  const form = page.getByRole('dialog', { name: 'Редактирование описания' }); const input = page.getByLabel('Описание задачи', { exact: true })
  await expect(input).toBeFocused(); await input.fill('Согласовать план https://example.test/plan')
  await page.mouse.click(1, 1); page.once('dialog', d => d.dismiss()); await page.keyboard.press('Escape'); await expect(input).toHaveText('Согласовать план https://example.test/plan')
  await form.getByRole('button', { name: 'Сохранить изменения', exact: true }).click(); await expect(form).toHaveCount(0)
  expect(writes).toHaveLength(1); expect(writes[0]).toMatchObject({ description: 'Согласовать план https://example.test/plan', videoConferenceUrl: 'https://meet.example.test/room', fileUrl: 'https://files.example.test/plan', priority: tasksFixture[0].priority })
  await expect(page.locator('.detail-description a')).toHaveAttribute('href', 'https://example.test/plan')
  await page.getByRole('button', { name: 'Изменить: описание', exact: true }).click(); await input.fill('Отменённый черновик'); page.once('dialog', d => d.accept()); await form.getByRole('button', { name: 'Отмена', exact: true }).click()
  await expect(page.locator('.detail-description')).toContainText('Согласовать план'); expect(writes).toHaveLength(1)
})
test('resource pencil edits independently; safe clickable area opens new tab; empty input clears and can be added again', async ({ page, context }) => {
  const writes = await setup(page)
  for (const [label, key, value] of [['видеоконференция', 'videoConferenceUrl', 'https://meet.example.test/new'], ['материал', 'fileUrl', 'https://files.example.test/new']] as const) {
    const pages = context.pages().length
    await page.getByRole('button', { name: `Изменить: ${label}`, exact: true }).click(); expect(context.pages()).toHaveLength(pages)
    const form = page.locator('.detail-inline-editor'); const input = form.getByRole('textbox'); await expect(input).toBeFocused(); await input.fill(value); await form.getByRole('button', { name: 'Сохранить', exact: true }).click(); await expect(form).toHaveCount(0)
    expect(writes.at(-1)?.[key]).toBe(value)
    const link = page.getByRole('link', { name: `Открыть: ${label}`, exact: true }); await expect(link).toHaveAttribute('href', value); await expect(link).toHaveAttribute('target', '_blank'); await expect(link).toHaveAttribute('rel', 'noopener noreferrer')
  }
  await context.route('https://meet.example.test/new', route => route.fulfill({ body: 'Conference fixture' }))
  const popup = page.waitForEvent('popup'); await page.getByRole('link', { name: 'Открыть: видеоконференция', exact: true }).click(); const tab = await popup; await expect(tab).toHaveURL('https://meet.example.test/new'); await tab.close()
  await page.getByRole('button', { name: 'Изменить: материал', exact: true }).click(); await page.locator('.detail-inline-editor input').fill(''); await page.locator('.detail-inline-editor').getByRole('button', { name: 'Сохранить', exact: true }).click(); await expect(page.getByRole('link', { name: 'Открыть: материал', exact: true })).toHaveCount(0); expect(writes.at(-1)?.fileUrl).toBe('')
  await page.getByRole('button', { name: /Материал Добавить ссылку/ }).click(); await page.locator('.detail-inline-editor input').fill('https://files.example.test/restored'); await page.locator('.detail-inline-editor').getByRole('button', { name: 'Сохранить', exact: true }).click(); await expect(page.getByRole('link', { name: 'Открыть: материал', exact: true })).toHaveAttribute('href', 'https://files.example.test/restored')
})
test('invalid links never produce writes; XSS description stays text', async ({ page }) => {
  const writes = await setup(page)
  await page.getByRole('button', { name: 'Изменить: видеоконференция', exact: true }).click(); const form = page.locator('.detail-inline-editor')
  for (const value of ['javascript:alert(1)', 'https://user:pass@example.test/private']) { await form.getByRole('textbox').fill(value); await form.getByRole('button', { name: 'Сохранить', exact: true }).click(); expect(await form.getByRole('textbox').evaluate((e: HTMLInputElement) => e.checkValidity())).toBe(false); expect(writes).toHaveLength(0) }
  await form.getByRole('button', { name: 'Отмена', exact: true }).click(); await page.getByRole('button', { name: 'Изменить: описание', exact: true }).click(); await page.getByLabel('Описание задачи', { exact: true }).fill('<img src=x onerror=alert(1)>'); await page.getByRole('dialog', { name: 'Редактирование описания' }).getByRole('button', { name: 'Сохранить изменения', exact: true }).click(); await expect(page.locator('.detail-description')).toHaveText('<img src=x onerror=alert(1)>'); await expect(page.locator('.detail-description img')).toHaveCount(0)
})
test('409 preserves draft; explicit reload retains it and uses latest version and other fields', async ({ page }) => {
  await setup(page); const writes: Record<string, unknown>[] = []; let latest = { ...tasksFixture[0], taskVersion: 8, priority: 'LOW' }
  await page.route('**/api/tasks/1', async route => { if (route.request().method() === 'PUT') { const body = route.request().postDataJSON(); writes.push(body); if (writes.length === 1) { await route.fulfill({ status: 409, json: {} }); return } expect(body.taskVersion).toBe(8); latest = { ...latest, ...body }; } await route.fulfill({ json: latest }) })
  await page.getByRole('button', { name: 'Изменить: описание', exact: true }).click(); const input = page.getByLabel('Описание задачи', { exact: true }); await input.fill('Сохранить мой черновик'); const save = page.getByRole('dialog', { name: 'Редактирование описания' }).getByRole('button', { name: 'Сохранить изменения', exact: true }); await save.click(); await expect(page.getByRole('alert')).toContainText('другом окне'); await expect(input).toHaveText('Сохранить мой черновик'); await expect(save).toBeDisabled(); expect(writes).toHaveLength(1)
  await page.getByRole('button', { name: 'Обновить карточку', exact: true }).click(); await expect(input).toHaveText('Сохранить мой черновик'); await expect(save).toBeEnabled(); await save.click(); await expect(page.locator('.detail-description')).toHaveText('Сохранить мой черновик'); expect(writes[1]).toMatchObject({ taskVersion: 8, priority: 'LOW', description: 'Сохранить мой черновик' })
})
test('network failure retains URL draft and allows retry without opening a new tab', async ({ page }) => {
  await setup(page); let calls = 0
  await page.route('**/api/tasks/1', async route => { if (route.request().method() === 'PUT') { calls++; if (calls === 1) { await route.fulfill({ status: 503, json: {} }); return } await route.fulfill({ json: { ...tasksFixture[0], ...route.request().postDataJSON(), taskVersion: 2 } }); return } await route.fulfill({ json: tasksFixture[0] }) })
  await page.getByRole('button', { name: 'Изменить: материал', exact: true }).click(); await page.locator('.detail-inline-editor input').fill('https://files.example.test/retry'); const save = page.locator('.detail-inline-editor').getByRole('button', { name: 'Сохранить', exact: true }); await save.click(); await expect(page.getByRole('alert')).toContainText('Не удалось'); await expect(page.locator('.detail-inline-editor input')).toHaveValue('https://files.example.test/retry'); await save.click(); await expect(page.getByRole('link', { name: 'Открыть: материал', exact: true })).toHaveAttribute('href', 'https://files.example.test/retry'); expect(calls).toBe(2)
})
for (const width of [1440, 1366, 1024, 768, 360]) for (const theme of ['dark', 'light']) test(`inline layout ${width} ${theme}`, async ({ page }, info) => {
  test.skip(info.project.name === 'mobile360' && width !== 360, 'Desktop widths are verified by the desktop project; phone touch emulation uses its actual width'); await page.setViewportSize({ width, height: 900 }); await page.addInitScript(t => localStorage.setItem('evagita.theme.7', t), theme); await setup(page)
  await page.screenshot({ path: info.outputPath('read.png'), fullPage: true }); await page.getByRole('button', { name: 'Изменить: описание', exact: true }).click(); await expect(page.getByLabel('Описание задачи')).toBeVisible(); expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true); await page.screenshot({ path: info.outputPath('description-edit.png'), fullPage: true }); await page.getByRole('dialog', { name: 'Редактирование описания' }).getByRole('button', { name: 'Отмена', exact: true }).click(); await page.getByRole('button', { name: 'Изменить: видеоконференция', exact: true }).click(); const box = await page.locator('.detail-inline-editor').boundingBox(); expect(box!.x).toBeGreaterThanOrEqual(0); expect(box!.x + box!.width).toBeLessThanOrEqual(width); await page.screenshot({ path: info.outputPath('url-edit.png'), fullPage: true })
})
