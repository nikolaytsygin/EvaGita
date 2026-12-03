import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { getDashboard } from '../api/dashboard'
import { getTasks, taskCalendarChanged } from '../api/tasks'
import { getProjects } from '../api/projects'
import type { Project } from '../types/project'
import type { Dashboard } from '../types/dashboard'
import type { Task } from '../types/task'
import './overview.css'

type Preview = Dashboard['taskPreview'][number]
const status = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
function dateLabel(date: string) {
  return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short', timeZone: 'UTC' }).format(new Date(date + 'T12:00:00Z'))
}
function TaskLink({ task, date, projectName }: { task: Preview; date?: string; projectName?: string }) {
  return <Link className={`overview-task${date ? ' overview-task--deadline' : ''}${task.status === 'DONE' ? ' overview-task--done' : ''}`} to={`/tasks/${task.id}`}>
    {!date && <span className="overview-task-marker" aria-hidden="true">{task.status === 'DONE' ? '✓' : ''}</span>}
    <span className="overview-task-copy">
      {date && <small className={date.startsWith('Просрочено') ? 'overview-deadline-date is-overdue' : 'overview-deadline-date'}>{date}</small>}
      <strong title={task.title}>{task.title}</strong>
      <span className="overview-task-meta"><span className={`overview-task-status overview-task-status--${task.status.toLowerCase()}`}>{status[task.status]}</span>
        {!date && task.status !== 'DONE' && <i className={`overview-priority overview-priority--${task.priority.toLowerCase()}`} aria-label={task.priority === 'HIGH' ? 'Высокий приоритет' : task.priority === 'MEDIUM' ? 'Средний приоритет' : 'Низкий приоритет'} />}
        {projectName && <small>{projectName}</small>}
      </span>
    </span>
  </Link>
}

export default function DashboardPage() {
  const [projects, setProjects] = useState<Project[]>([])
  const [data, setData] = useState<Dashboard | null>(null)
  const [today, setToday] = useState<Task[]>([])
  const [error, setError] = useState(false)
  const [todayError, setTodayError] = useState(false)
  const [todayLoading, setTodayLoading] = useState(true)
  const [retry, setRetry] = useState(0)

  useEffect(() => {
    let active = true
    async function load() {
      setError(false)
      setTodayError(false)
      setTodayLoading(true)
      void getProjects().then(rows => { if (active) setProjects(rows) }).catch(() => { /* Optional project labels do not block the daily plan. */ })
      try {
        const summary = await getDashboard()
        if (!active) return
        setData(summary)
        try {
          const tasks = await getTasks({ dueDateFrom: summary.businessDate, dueDateTo: summary.businessDate })
          if (active) setToday(tasks.filter(task => task.dueDate === summary.businessDate))
        } catch { if (active) setTodayError(true) }
        finally { if (active) setTodayLoading(false) }
      } catch { if (active) setError(true) }
    }
    void load()
    const refresh = () => { void load() }
    window.addEventListener(taskCalendarChanged, refresh)
    return () => { active = false; window.removeEventListener(taskCalendarChanged, refresh) }
  }, [retry])

  if (error) return <main className="workspace-page overview-page"><h1>Рабочий день</h1><p role="alert">Не удалось загрузить обзор.</p><button onClick={() => setRetry(value => value + 1)}>Повторить загрузку</button></main>
  if (!data) return <main className="workspace-page overview-page" aria-busy="true"><h1>Рабочий день</h1><p role="status">Собираем ваш рабочий день…</p></main>

  const complete = data.totalTasks ? Math.round(data.doneTasks / data.totalTasks * 100) : 0
  const openToday = today.filter(task => task.status !== 'DONE').sort((a, b) => {
    const rank = { HIGH: 0, MEDIUM: 1, LOW: 2 }
    return rank[a.priority] - rank[b.priority] || a.id - b.id
  })
  const deadlines = data.taskPreview.filter(task => task.status !== 'DONE' && task.dueDate && task.dueDate !== data.businessDate).slice(0, 3)
  const todayUrl = `/tasks?dueDateFrom=${data.businessDate}&dueDateTo=${data.businessDate}`

  const fullDate = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' }).format(new Date(data.businessDate + 'T12:00:00Z')).replace(/ г\.$/, '')
  const weekday = new Intl.DateTimeFormat('ru-RU', { weekday: 'long', timeZone: 'UTC' }).format(new Date(data.businessDate + 'T12:00:00Z'))
  const completedToday = today.filter(task => task.status === 'DONE')
  const addTodayUrl = `${todayUrl}&create=1`

  return <main className="workspace-page overview-page">
    <header className="overview-heading"><div><h1><time dateTime={data.businessDate}>{fullDate}</time></h1><p className="overview-weekday">{weekday}</p></div><Link className="button-link primary-action" to="/tasks?create=1">+ Новая задача</Link></header>
    <section className="overview-metrics" aria-label="Сводка задач">
      {[['На сегодня', todayError || todayLoading ? '—' : openToday.length, 'teal'], ['В работе', data.inProgressTasks, 'blue'], ['Открыто', Math.max(0, data.totalTasks - data.doneTasks), 'neutral'], ['Просрочено', data.overdueTasks, 'amber']].map(([label, count, color]) => <div className={`overview-metric overview-metric--${color}`} key={label}><span>{label}</span><strong>{count}</strong><i aria-hidden="true" /></div>)}
    </section>
    <section className="overview-progress" aria-label="Прогресс задач"><span>Завершено <b>{data.doneTasks} из {data.totalTasks}</b></span><div className="overview-progress-track" role="progressbar" aria-label="Доля завершённых задач" aria-valuenow={complete} aria-valuemin={0} aria-valuemax={100}><span style={{ width: `${complete}%` }} /></div><strong>{complete}%</strong></section>
    <div className="overview-sections">
      <section className="overview-card" aria-labelledby="today-heading"><div className="overview-card-heading"><h2 id="today-heading">Задачи на сегодня {!todayLoading && !todayError && <span className="overview-count" aria-label={`Открытых задач: ${openToday.length}`}>{openToday.length}</span>}</h2><Link to={todayUrl}>Все задачи</Link></div>
        {todayLoading ? <p role="status">Загружаем план на сегодня…</p> : todayError ? <div className="overview-empty"><p role="alert">Не удалось загрузить задачи на сегодня.</p><button onClick={() => setRetry(value => value + 1)}>Повторить</button></div> : today.length ? <div className="overview-focus-list">{!openToday.length && <p role="status">План на сегодня выполнен.</p>}{openToday.slice(0, 3).map(task => <TaskLink key={task.id} task={task} projectName={projects.find(project => project.id === task.projectId)?.name} />)}{completedToday.slice(0, 1).map(task => <TaskLink key={task.id} task={task} />)}{openToday.length > 3 && <Link className="overview-more" to={todayUrl}>Ещё {openToday.length - 3} — в задачах</Link>}</div> : <div className="overview-empty"><h3>На сегодня задач нет</h3><p>Добавьте задачу со сроком на эту дату.</p></div>}
        <Link className="overview-card-footer" to={addTodayUrl}>Добавить задачу на сегодня</Link>
      </section>
      <section className="overview-card overview-deadlines" aria-labelledby="deadlines-heading"><div className="overview-card-heading"><h2 id="deadlines-heading">Ближайшие сроки</h2></div>{deadlines.length ? deadlines.map(task => <TaskLink key={task.id} task={task} date={`${task.dueDate! < data.businessDate ? 'Просрочено: ' : ''}${dateLabel(task.dueDate!)}`} />) : <div className="overview-empty"><p>В ближайших задачах нет других сроков.</p></div>}<Link className="overview-card-footer" to="/tasks">Открыть задачи</Link></section>
    </div>
  </main>
}
