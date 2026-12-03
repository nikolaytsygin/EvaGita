import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { getParticipants } from '../api/taskSharing'
import type { Task } from '../types/task'

// Read metadata only for visible cards, with a bounded number of requests.
let activeReads = 0
const waiting: Array<() => void> = []
function scheduleRead(read: () => Promise<void>) {
  const start = () => {
    activeReads++
    void read().finally(() => { activeReads--; waiting.shift()?.() })
  }
  if (activeReads < 4) start()
  else waiting.push(start)
}
const statuses = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorities = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }
export function AccessIcon({ shared }: { shared: boolean }) {
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{shared ? <><circle cx="9" cy="7" r="4" /><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75" /></> : <><rect x="5" y="10" width="14" height="11" rx="2" /><path d="M8 10V7a4 4 0 0 1 8 0v3" /></>}</svg>
}
export default function WeekTaskCard({ task, projectName, businessDate, metadataRevision, busy, onMove, onDrag }: {
  task: Task; projectName?: string; businessDate: string; metadataRevision: number; busy: boolean
  onMove: (task: Task) => void; onDrag: (id: number | null) => void
}) {
  const ref = useRef<HTMLElement>(null)
  const [access, setAccess] = useState<'loading' | 'shared' | 'personal' | 'pending' | 'error'>('loading')
  const [retry, setRetry] = useState(0)
  useEffect(() => {
    let live = true
    let requested = false
    const read = () => {
      if (requested) return
      requested = true
      scheduleRead(async () => {
        if (!live) return
        try {
          const participants = await getParticipants(task.id)
          if (live) setAccess(participants.some(p => p.state === 'ACCEPTED') ? 'shared' : participants.some(p => p.state === 'PENDING') ? 'pending' : 'personal')
        } catch { if (live) setAccess('error') }
      })
    }
    const observer = new IntersectionObserver(entries => { if (entries.some(e => e.isIntersecting)) { observer.disconnect(); read() } })
    if (ref.current) observer.observe(ref.current)
    return () => { live = false; observer.disconnect() }
  }, [task.id, metadataRevision, retry])
  // Dates are calendar dates from the server, not browser-local timestamps.
  const daysLeft = task.dueDate ? (Date.parse(task.dueDate + 'T12:00:00Z') - Date.parse(businessDate + 'T12:00:00Z')) / 86_400_000 : null
  const deadline = daysLeft === null || !Number.isFinite(daysLeft) ? 'neutral' : daysLeft < 1 ? 'urgent' : daysLeft < 3 ? 'soon' : 'later'
  const overdue = !!task.dueDate && task.dueDate < businessDate
  const date = task.dueDate ? new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', timeZone: 'UTC' }).format(new Date(task.dueDate + 'T12:00:00Z')) : 'Без срока'
  return <article ref={ref} className={`week-task-card week-task-card--${deadline}${overdue ? ' is-overdue' : ''}`} data-deadline={deadline} draggable={!busy} data-task-id={task.id}
    onDragStart={event => { if (busy) { event.preventDefault(); return }; event.dataTransfer.setData('application/x-evagita-task', String(task.id)); event.dataTransfer.effectAllowed = 'move'; onDrag(task.id) }} onDragEnd={() => onDrag(null)}>
    <div className="week-card-top"><span>{date}{overdue ? ' · просрочено' : ''}</span>
      {access === 'error' ? <button className="week-access-retry" onClick={() => setRetry(value => value + 1)} title="Повторить проверку участников">Доступ: повторить</button> : <span className={`week-access ${access === 'shared' ? 'is-shared' : ''}`} title={access === 'shared' ? 'Есть принявшие приглашение участники задачи' : access === 'pending' ? 'Приглашение ещё не принято' : access === 'loading' ? 'Проверяем участников задачи' : 'У задачи нет активных участников'}><AccessIcon shared={access === 'shared' || access === 'pending'} />{access === 'shared' ? 'Общая' : access === 'pending' ? 'Приглашение' : access === 'loading' ? 'Проверяем…' : 'Личная'}</span>}
      <button className="week-move" aria-label={`Перенести задачу «${task.title}»`} title="Изменить срок задачи" disabled={busy} onClick={() => onMove(task)}>⠿</button>
    </div>
    <h3><Link to={`/tasks/${task.id}`} draggable={false}>{task.title}</Link></h3>
    <div className="week-card-status"><span className={`week-status week-status--${task.status.toLowerCase()}`}>{statuses[task.status]}</span><span className={`week-priority week-priority--${task.priority.toLowerCase()}`}><i aria-hidden="true" />{priorities[task.priority]}</span></div>
    <div className="week-card-associations">{task.projectId ? projectName ? <Link className="week-project" to={`/projects/${task.projectId}`}>{projectName}</Link> : <span className="week-project">Проект недоступен</span> : <span className="week-project">Без проекта</span>}
      <span className="week-tags">{task.tags.map(tag => <Link key={tag.id} to={`/tasks?tagId=${tag.id}`}><span>#</span>{tag.name}</Link>)}</span>
    </div>
  </article>
}
