import type { Page } from '@playwright/test'

export const dashboardFixture = {
  totalTasks: 8,
  todoTasks: 3,
  inProgressTasks: 2,
  doneTasks: 3,
  lowPriorityTasks: 2,
  mediumPriorityTasks: 3,
  highPriorityTasks: 3,
  overdueTasks: 1,
  businessDate: '2026-11-07',
  taskPreview: [
    { id: 1, title: 'Закрыть квартальный отчёт', status: 'IN_PROGRESS', priority: 'HIGH', dueDate: '2026-11-07' },
    { id: 2, title: 'Проверить просроченный договор', status: 'TODO', priority: 'HIGH', dueDate: '2026-11-06' },
    { id: 3, title: 'Подготовить встречу команды', status: 'TODO', priority: 'MEDIUM', dueDate: '2026-11-10' },
    { id: 4, title: 'Обновить документацию', status: 'DONE', priority: 'LOW', dueDate: '2026-11-05' },
  ],
}

export const tasksFixture = dashboardFixture.taskPreview.map((task, index) => ({
  ...task,
  description: index === 0 ? 'Собрать финальные данные и отправить отчёт.' : null,
  projectId: index < 2 ? 1 : null,
  tags: index === 0 ? [{ id: 1, name: 'важное' }] : [],
  createdAt: '2026-11-01T08:00:00',
  updatedAt: '2026-11-07T08:00:00',
  taskVersion: 1,
}))

export const notificationsFixture = [
  { id: 1, type: 'TASK_OVERDUE', message: 'Задача «Проверить просроченный договор» просрочена.', read: false, createdAt: '2026-11-07T08:00:00Z', updatedAt: '2026-11-07T08:00:00Z' },
  { id: 2, type: 'TASK_COMPLETED', message: 'Задача «Обновить документацию» завершена.', read: true, createdAt: '2026-11-06T16:30:00Z', updatedAt: '2026-11-06T16:30:00Z' },
]

export async function installDashboardMocks(page: Page) {
  await page.route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }),
  )
  await page.route('**/api/**', async (route) => {
    const url = new URL(route.request().url())
    const path = url.pathname
    let body: unknown
    if (path.startsWith('/api/task-sharing/')) body = []
    else if (path.endsWith('/auth/me')) body = { id: 7, username: 'Алексей', email: 'visual@example.test' }
    else if (path.endsWith('/auth/csrf')) body = { token: 'visual-test-csrf-token' }
    else if (path.endsWith('/dashboard')) body = dashboardFixture
    else if (path.endsWith('/tasks') || path.endsWith('/tasks/search')) body = tasksFixture
    else if (/\/tasks\/\d+\/tags$/.test(path)) body = []
    else if (/\/api\/tasks\/\d+$/.test(path)) body = tasksFixture.find((task) => path.endsWith(`/${task.id}`))
    else if (path === '/api/projects/1') body = { id: 1, name: 'EvaGita', description: 'Рабочий проект' }
    else if (path.endsWith('/projects')) body = [{ id: 1, name: 'EvaGita' }, { id: 2, name: 'Портфолио' }]
    else if (path.endsWith('/tags')) body = [{ id: 1, name: 'важное' }, { id: 2, name: 'команда' }]
    else if (path.endsWith('/daily-notes')) body = { todayNote: 'Собрать главное на сегодня.', tomorrowNote: 'Подготовить план на завтра.', businessDate: '2026-11-07', updatedAt: '2026-11-07T08:00:00', version: 2 }
    else if (path.endsWith('/calendar')) body = { businessDate: '2026-11-07', from: '2026-11-01', to: '2026-11-30', tasks: dashboardFixture.taskPreview }
    else if (path.endsWith('/notifications/unread/count')) body = 2
    else if (path.endsWith('/notifications')) body = notificationsFixture
    else if (path.endsWith('/notifications/unread')) body = notificationsFixture.filter((item) => !item.read)
    else { await route.continue(); return }
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) })
  })
  await page.addInitScript(() => {
    localStorage.setItem('evagita_token', 'visual-test-token')
    localStorage.setItem('evagita_user', JSON.stringify({ id: 7, username: 'Алексей', email: 'visual@example.test' }))
  })
}
