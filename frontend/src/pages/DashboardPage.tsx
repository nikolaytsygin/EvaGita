import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { isAxiosError } from 'axios'
import { getDashboard } from '../api/dashboard'
import { getTasks, taskCalendarChanged, updateTask } from '../api/tasks'
import { getProjects } from '../api/projects'
import type { Project } from '../types/project'
import type { Dashboard } from '../types/dashboard'
import type { Task } from '../types/task'
import WeekTaskCard from '../components/WeekTaskCard'
import DateInput from '../components/DateInput'
import './overview.css'

function shiftDate(date: string, days: number) {
  const value = new Date(date + 'T12:00:00Z')
  value.setUTCDate(value.getUTCDate() + days)
  return value.toISOString().slice(0, 10)
}
function format(date: string, options: Intl.DateTimeFormatOptions) {
  return new Intl.DateTimeFormat('ru-RU', { ...options, timeZone: 'UTC' }).format(new Date(date + 'T12:00:00Z'))
}
export default function DashboardPage() {
  const [projects, setProjects] = useState<Project[]>([])
  const [data, setData] = useState<Dashboard | null>(null)
  const [tasks, setTasks] = useState<Task[]>([])
  const [error, setError] = useState(false)
  const [tasksError, setTasksError] = useState(false)
  const [tasksLoading, setTasksLoading] = useState(true)
  const [retry, setRetry] = useState(0)
  const [draggedId, setDraggedId] = useState<number | null>(null)
  const [dropTarget, setDropTarget] = useState('')
  const [moving, setMoving] = useState(false)
  const [moveError, setMoveError] = useState('')
  const [notice, setNotice] = useState('')
  const [moveTask, setMoveTask] = useState<Task | null>(null)
  const [moveDate, setMoveDate] = useState('')
  const dialog = useRef<HTMLDialogElement>(null)
  const moveTrigger = useRef<HTMLElement | null>(null)
  const generation = useRef(0)
  const mutation = useRef(false)
  useEffect(() => {
    let active = true
    async function load() {
      const current = ++generation.current
      setError(false); setTasksError(false); setTasksLoading(true)
      void getProjects().then(rows => { if (active && current === generation.current) setProjects(rows) }).catch(() => { /* Labels are optional; task loading stays independent. */ })
      try {
        const summary = await getDashboard()
        if (!active || current !== generation.current) return
        setData(summary)
        try {
          const rows = await getTasks()
          if (active && current === generation.current) setTasks(rows)
        } catch { if (active && current === generation.current) setTasksError(true) }
        finally { if (active && current === generation.current) setTasksLoading(false) }
      } catch { if (active && current === generation.current) setError(true) }
    }
    void load()
    const refresh = () => { void load() }
    window.addEventListener(taskCalendarChanged, refresh)
    return () => { active = false; window.removeEventListener(taskCalendarChanged, refresh) }
  }, [retry])
  useEffect(() => {
    if (moveTask && dialog.current && !dialog.current.open) dialog.current.showModal()
  }, [moveTask])

  function openMove(task: Task, date?: string) {
    moveTrigger.current = document.activeElement instanceof HTMLElement ? document.activeElement : null
    setMoveError(''); setMoveDate(date ?? task.dueDate ?? ''); setMoveTask(task)
  }
  async function move(task: Task, dueDate: string | null) {
    if (mutation.current || task.dueDate === dueDate) return
    mutation.current = true; setMoving(true); setMoveError(''); setNotice('')
    try {
      await updateTask(task.id, { title: task.title, description: task.description ?? '', status: task.status, priority: task.priority, projectId: task.projectId, dueDate, videoConferenceUrl: task.videoConferenceUrl, fileUrl: task.fileUrl, taskVersion: task.taskVersion })
      setNotice(`Срок задачи «${task.title}» изменён.`)
      dialog.current?.close(); setMoveTask(null)
    } catch (failure) {
      setMoveError(isAxiosError(failure) && failure.response?.status === 409 ? 'Задача уже изменена. Обновите доску перед повторным переносом.' : 'Не удалось перенести задачу. Срок не подтверждён сервером.')
    } finally { mutation.current = false; setMoving(false) }
  }
  function submitMove(event: FormEvent) {
    event.preventDefault()
    if (!moveTask) return
    if (moveTask.dueDate === (moveDate || null)) { dialog.current?.close(); return }
    void move(moveTask, moveDate || null)
  }
  if (error) return <main className="workspace-page week-page"><h1>Рабочий день</h1><p role="alert">Не удалось загрузить обзор.</p><button onClick={() => setRetry(value => value + 1)}>Повторить загрузку</button></main>
  if (!data) return <main className="workspace-page week-page" aria-busy="true"><h1>Рабочий день</h1><p role="status">Собираем ваш рабочий день…</p></main>
  const date = data.businessDate
  const tomorrow = shiftDate(date, 1)
  const weekday = new Date(date + 'T12:00:00Z').getUTCDay()
  const monday = shiftDate(date, -(weekday === 0 ? 6 : weekday - 1))
  const open = tasks.filter(task => task.status !== 'DONE').sort((a, b) => {
    const rank = { HIGH: 0, MEDIUM: 1, LOW: 2 }
    return (a.dueDate ?? '9999').localeCompare(b.dueDate ?? '9999') || rank[a.priority] - rank[b.priority] || a.id - b.id
  })
  const todayCount = open.filter(task => task.dueDate === date).length
  const overdue = open.filter(task => task.dueDate && task.dueDate < date).length
  const columns = [
    { id: 'today', title: 'Сегодня', caption: overdue ? `В том числе просроченных: ${overdue}` : format(date, { weekday: 'long' }), number: format(date, { day: 'numeric' }), date, rows: open.filter(task => task.dueDate && task.dueDate <= date) },
    { id: 'tomorrow', title: 'Завтра', caption: format(tomorrow, { weekday: 'long' }), number: format(tomorrow, { day: 'numeric' }), date: tomorrow, rows: open.filter(task => task.dueDate === tomorrow) },
    { id: 'later', title: 'Позже', caption: 'Следующие дни и без срока', number: '', date: '', rows: open.filter(task => !task.dueDate || task.dueDate > tomorrow) },
  ]
  return <main className="workspace-page week-page">
    <header className="week-heading"><div><h1><time dateTime={date}>{format(date, { day: 'numeric', month: 'long' })}</time></h1><p>{format(date, { weekday: 'long' })}, {date.slice(0, 4)}</p></div><Link className="button-link primary-action" to="/tasks?create=1">+ Новая задача</Link></header>
    <nav className="week-strip" aria-label="Дни текущей недели">{Array.from({ length: 7 }, (_, index) => {
      const day = shiftDate(monday, index)
      return <Link key={day} to={`/tasks?dueDateFrom=${day}&dueDateTo=${day}`} aria-current={day === date ? 'date' : undefined} aria-label={`Задачи на ${format(day, { day: 'numeric', month: 'long' })}`}><span>{format(day, { weekday: 'short' })}</span><b>{format(day, { day: 'numeric' })}</b></Link>
    })}</nav>
    <div className="week-deadline-legend" aria-label="Цвета сроков задач"><span><i className="week-legend-urgent" aria-hidden="true" />Сегодня и просроченные</span><span><i className="week-legend-soon" aria-hidden="true" />Завтра и послезавтра</span><span><i className="week-legend-later" aria-hidden="true" />Через 3 дня и позднее</span><span><i className="week-legend-neutral" aria-hidden="true" />Без срока</span></div>
    {notice && <p className="week-notice" role="status">{notice}</p>}
    {moveError && !moveTask && <div className="week-error" role="alert">{moveError}<button onClick={() => { setMoveError(''); setRetry(value => value + 1) }}>Обновить доску</button></div>}
    {tasksLoading ? <p role="status">Загружаем задачи…</p> : tasksError ? <div className="week-error"><p role="alert">Не удалось загрузить задачи.</p><button onClick={() => setRetry(value => value + 1)}>Повторить</button></div> : <div className="week-board" aria-label="План задач по дням">{columns.map(column => <section key={column.id} className={`week-lane week-lane--${column.id}${dropTarget === column.id ? ' is-drop-target' : ''}`} aria-labelledby={`week-${column.id}`}
      onDragOver={event => { if (draggedId !== null && !moving) { event.preventDefault(); event.dataTransfer.dropEffect = 'move'; setDropTarget(column.id) } }}
      onDragLeave={event => { if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setDropTarget('') }}
      onDrop={event => { event.preventDefault(); setDropTarget(''); const id = Number(event.dataTransfer.getData('application/x-evagita-task')); const task = open.find(row => row.id === id && row.id === draggedId); setDraggedId(null); if (!task || moving) return; if (column.date) void move(task, column.date); else openMove(task, task.dueDate && task.dueDate > tomorrow ? task.dueDate : shiftDate(date, 2)) }}>
      <div className="week-lane-head"><div><h2 id={`week-${column.id}`}>{column.title} <small>{column.rows.length}</small></h2><p>{column.caption}</p></div><b aria-hidden="true">{column.number || '…'}</b></div>
      <div className="week-lane-list" tabIndex={0} aria-label={`Задачи: ${column.title}`}>{column.rows.length ? column.rows.map(task => <WeekTaskCard key={task.id} task={task} projectName={projects.find(project => project.id === task.projectId)?.name} businessDate={date} metadataRevision={retry} busy={moving} onMove={task => openMove(task)} onDrag={setDraggedId} />) : <p className="week-lane-empty">{column.id === 'today' ? 'На сегодня задач нет' : column.id === 'tomorrow' ? 'Завтра пока свободно' : 'Других открытых задач нет'}</p>}</div>
      <Link className="week-lane-add" to={column.date ? `/tasks?dueDateFrom=${column.date}&dueDateTo=${column.date}&create=1` : '/tasks?create=1'}>{column.id === 'today' ? 'Добавить задачу на сегодня' : '+ Добавить задачу'}</Link>
    </section>)}</div>}
    <section className="week-metrics" aria-label="Сводка задач">{[['На сегодня', tasksError || tasksLoading ? '—' : todayCount], ['В работе', data.inProgressTasks], ['Открыто', Math.max(0, data.totalTasks - data.doneTasks)], ['Просрочено', data.overdueTasks]].map(([label, count]) => <div key={label}><span>{label}</span><strong>{count}</strong></div>)}</section>
    <div className="week-footer"><span>Ваши задачи · Общая — есть участники</span><Link to="/tasks">Все задачи и приглашения</Link></div>
    <dialog ref={dialog} className="week-move-dialog" aria-labelledby="week-move-title" onCancel={event => { if (moving) event.preventDefault() }} onClose={() => { setMoveTask(null); moveTrigger.current?.focus() }}>
      <h2 id="week-move-title">Перенести задачу</h2><p>{moveTask?.title}</p><form onSubmit={submitMove}><label>Новый срок<DateInput label="Новый срок" value={moveDate} onChange={setMoveDate} /></label>{moveError && <div><p role="alert">{moveError}</p><button type="button" disabled={moving} onClick={() => { dialog.current?.close(); setMoveError(''); setRetry(value => value + 1) }}>Обновить доску</button></div>}<div><button type="submit" disabled={moving}>{moving ? 'Сохраняем…' : 'Перенести'}</button><button type="button" disabled={moving} onClick={() => dialog.current?.close()}>Отмена</button></div></form>
    </dialog>
  </main>
}
