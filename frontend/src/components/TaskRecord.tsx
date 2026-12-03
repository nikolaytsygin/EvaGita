import { useRef, useState } from 'react'
import { isAxiosError } from 'axios'
import { Link } from 'react-router-dom'
import LinkifiedText from './LinkifiedText'
import DateInput from './DateInput'
import TaskParticipants from './TaskParticipants'
import { httpHref } from '../utils/httpLink'
import { getTaskById, updateTask } from '../api/tasks'
import { addTagToTask, getTaskTags, removeTagFromTask } from '../api/taskTags'
import type { Task, TaskRequest, Tag } from '../types/task'
import type { Project } from '../types/project'
import './task-detail.css'
const statuses = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorities = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }
type Field = 'dueDate' | 'priority' | 'projectId' | 'tags' | 'status'
export default function TaskRecord({ task, projects, tags, catalogsLoading, onEdit, onSaved }: { task: Task; projects: Project[]; tags: Tag[]; catalogsLoading: boolean; onEdit: () => void; onSaved: (task: Task) => void }) {
  const [field, setField] = useState<Field | null>(null)
  const [date, setDate] = useState('')
  const [selected, setSelected] = useState<number[]>([])
  const [query, setQuery] = useState('')
  const [busy, setBusy] = useState(false)
  const flight = useRef(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const trigger = useRef<HTMLButtonElement | null>(null)
  function close() { setField(null); trigger.current?.focus() }
  function open(next: Field, button: HTMLButtonElement) {
    if (busy) return
    trigger.current = button; setField(field === next ? null : next); setError(''); setNotice(''); setQuery('')
    setDate(task.dueDate || ''); setSelected(task.tags.map(tag => tag.id))
  }
  async function save(patch?: Partial<TaskRequest>) {
    if (flight.current) return
    flight.current = true; setBusy(true); setError(''); setNotice('')
    try {
      if (patch) {
        const saved = await updateTask(task.id, { title: task.title, description: task.description || '', status: task.status, priority: task.priority, dueDate: task.dueDate, projectId: task.projectId, videoConferenceUrl: task.videoConferenceUrl, fileUrl: task.fileUrl, taskVersion: task.taskVersion, ...patch })
        onSaved(saved)
      } else {
        const current = await getTaskTags(task.id)
        for (const id of selected.filter(id => !current.some(tag => tag.id === id))) await addTagToTask(task.id, id)
        for (const tag of current.filter(tag => !selected.includes(tag.id))) await removeTagFromTask(task.id, tag.id)
        onSaved(await getTaskById(task.id))
      }
      close(); setNotice('Изменения сохранены.')
    } catch (failure) {
      setError(isAxiosError(failure) && failure.response?.status === 409
        ? 'Задача изменилась в другом окне. Обнови карточку и проверь изменения перед сохранением.'
        : field === 'tags' ? 'Не все теги сохранены. Повтори применение: уже выполненные изменения не дублируются.' : 'Не удалось сохранить изменение. Повтори попытку.')
    } finally { flight.current = false; setBusy(false) }
  }
  async function reload() {
    if (flight.current) return
    flight.current = true; setBusy(true)
    try { onSaved(await getTaskById(task.id)); close(); setError(''); setNotice('Карточка обновлена. Проверь значения перед изменением.') }
    catch { setError('Не удалось обновить карточку.') }
    finally { flight.current = false; setBusy(false) }
  }
  const control = (key: Field, label: string, value: React.ReactNode) => <button type="button" className={`detail-value ${key === 'priority' ? `detail-priority--${task.priority.toLowerCase()}` : key === 'status' ? 'detail-value--status' : ''}`} title={typeof value === 'string' ? value : undefined} aria-label={`Изменить: ${label}`} aria-expanded={field === key} disabled={busy || (catalogsLoading && (key === 'tags' || key === 'projectId'))} onClick={event => open(key, event.currentTarget)}><span className="detail-value-text">{value}</span><span aria-hidden="true">⌄</span></button>
  const picker = (key: Field) => field === key && <div className="detail-picker" role="group" aria-label={`Выбор: ${key}`} onKeyDown={event => { if (event.key === 'Escape' && !busy) { event.stopPropagation(); close() } }}>
    {key === 'dueDate' && <><DateInput value={date} onChange={setDate} label="Новый срок" /><div className="detail-picker-actions"><button type="button" disabled={busy} onClick={() => void save({ dueDate: null })}>Без срока</button><button type="button" disabled={busy || !date} onClick={() => void save({ dueDate: date })}>Применить</button></div></>}
    {(key === 'priority' || key === 'status') && <div role="listbox" aria-label={key === 'priority' ? 'Новый приоритет' : 'Новый статус'} className="detail-choice-list">{Object.entries(key === 'priority' ? priorities : statuses).map(([id, name]) => <button autoFocus={task[key] === id} type="button" role="option" aria-selected={task[key] === id} className={key === 'priority' ? `detail-priority--${id.toLowerCase()}` : ''} disabled={busy} key={id} onClick={() => void save({ [key]: id })}>{name}{task[key] === id ? ' ✓' : ''}</button>)}</div>}
    {(key === 'tags' || key === 'projectId') && <><input autoFocus aria-label={key === 'tags' ? 'Найти тег' : 'Найти проект'} placeholder={key === 'tags' ? 'Найти тег' : 'Найти проект'} value={query} onChange={event => setQuery(event.target.value)} /><div className="detail-options">
      {key === 'projectId' ? <><button type="button" disabled={busy} onClick={() => void save({ projectId: null })}>Без проекта</button>{projects.filter(project => project.name.toLowerCase().includes(query.toLowerCase())).map(project => <button type="button" disabled={busy} key={project.id} onClick={() => void save({ projectId: project.id })}>{project.name}{task.projectId === project.id ? ' ✓' : ''}</button>)}</> : tags.filter(tag => tag.name.toLowerCase().includes(query.toLowerCase())).map(tag => <label key={tag.id}><input type="checkbox" disabled={busy} checked={selected.includes(tag.id)} onChange={event => setSelected(event.target.checked ? [...selected, tag.id] : selected.filter(id => id !== tag.id))} />#{tag.name}</label>)}
    </div>{key === 'tags' && <button type="button" disabled={busy} onClick={() => void save()}>Применить теги</button>}</>}
    <button type="button" className="detail-picker-close" disabled={busy} onClick={close}>Отмена</button>
  </div>
  const resource = (url: string | null | undefined, title: string, action: string) => {
    const href = url && httpHref(url)
    return href ? <div className="detail-resource"><span className="detail-resource-icon" aria-hidden="true">{title === 'Видеоконференция' ? '▷' : '▱'}</span><div><strong>{title}</strong><small>{new URL(href).hostname}</small></div><a href={href} target="_blank" rel="noopener noreferrer">{action} ↗</a></div> : null
  }
  return <article className="collaborative-record">
    <nav className="breadcrumbs" aria-label="Путь к задаче"><Link to="/tasks">Задачи</Link><span>/</span><span>{projects.find(project => project.id === task.projectId)?.name || 'Без проекта'}</span></nav>
    <header className="detail-heading"><h1><LinkifiedText text={task.title} /></h1><button type="button" disabled={busy || field !== null} onClick={onEdit}>✎ Изменить задачу</button></header>
    <dl className="detail-properties" aria-label="Параметры задачи">{([['status', 'Статус', statuses[task.status]], ['dueDate', 'Срок', task.dueDate ? task.dueDate.split('-').reverse().join('.') : 'Без срока'], ['priority', 'Приоритет', priorities[task.priority]], ['projectId', 'Проект', projects.find(project => project.id === task.projectId)?.name || 'Без проекта'], ['tags', 'Теги', task.tags.length ? task.tags.map(tag => `#${tag.name}`).join('  ') : 'Добавить теги']] as const).map(([key, label, value]) => <div key={key}><dt>{label}</dt><dd>{control(key, label.toLowerCase(), value)}{picker(key)}</dd></div>)}</dl>
    <div className="detail-body"><div className="detail-content"><section><h2>Описание</h2>{task.description ? <p className="detail-description"><LinkifiedText text={task.description} /></p> : <button type="button" className="detail-empty-action" onClick={onEdit}>Добавить описание</button>}</section>
    {busy && <p role="status">Сохраняем…</p>}{notice && <p role="status" className="detail-notice">{notice}</p>}{error && <div role="alert" className="detail-error"><p>{error}</p><button type="button" disabled={busy} onClick={() => void reload()}>Обновить карточку</button></div>}
    <section className="detail-resources"><h2>Ссылки и материалы</h2>{resource(task.videoConferenceUrl, 'Видеоконференция', 'Подключиться')}{resource(task.fileUrl, 'Файл в хранилище', 'Открыть')}{!task.videoConferenceUrl && !task.fileUrl && <button type="button" className="detail-empty-action" onClick={onEdit}>Добавить встречу или ссылку на файл</button>}</section>
    </div><TaskParticipants taskId={task.id} /></div>
  </article>
}
