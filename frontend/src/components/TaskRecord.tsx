import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { isAxiosError } from 'axios'
import { Link } from 'react-router-dom'
import LinkifiedText from './LinkifiedText'
import DateInput from './DateInput'
import TaskParticipants from './TaskParticipants'
import HttpUrlInput from './HttpUrlInput'
import UiIcon from './UiIcon'
import { httpHref } from '../utils/httpLink'
import { getTaskById, updateTask } from '../api/tasks'
import type { Task, TaskRequest } from '../types/task'
import type { Project } from '../types/project'
const DescriptionEditor = lazy(() => import('./description/DescriptionEditor'))
import DescriptionView from './description/DescriptionView'
import './task-detail.css'
const statuses = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorities = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }
type Property = 'dueDate' | 'priority' | 'projectId' | 'status'
type Content = 'description' | 'videoConferenceUrl' | 'fileUrl' | 'locationUrl'
type Field = Property | Content
const isContent = (field: Field | null): field is Content => field === 'description' || field === 'videoConferenceUrl' || field === 'fileUrl' || field === 'locationUrl'
export default function TaskRecord({ task, projects, catalogsLoading, onEdit, onSaved }: { task: Task; projects: Project[]; catalogsLoading: boolean; onEdit: () => void; onSaved: (task: Task) => void }) {
  const [field, setField] = useState<Field | null>(null)
  const [date, setDate] = useState('')
  const [query, setQuery] = useState('')
  const [draft, setDraft] = useState('')
  const [conflict, setConflict] = useState(false)
  const properties = useRef<HTMLDListElement>(null)
  const [busy, setBusy] = useState(false)
  const flight = useRef(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const trigger = useRef<HTMLButtonElement | null>(null)
  const restoreFocus = useRef(false)
  useEffect(() => { if (field === null && !busy && restoreFocus.current) { restoreFocus.current = false; trigger.current?.focus() } }, [field, busy])
  // Dismiss property popovers without stealing focus from the outside target.
  // Inline content drafts are closed only by an explicit Save/Cancel action.
  useEffect(() => {
    if (!field || isContent(field)) return
    const outside = (event: Event) => {
      const target = event.target
      if (!flight.current && target instanceof Node && !properties.current?.querySelector(`[data-property="${field}"]`)?.contains(target)) setField(null)
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !flight.current) { event.preventDefault(); setField(null); trigger.current?.focus() }
    }
    document.addEventListener('pointerdown', outside)
    document.addEventListener('focusin', outside)
    document.addEventListener('keydown', escape)
    return () => { document.removeEventListener('pointerdown', outside); document.removeEventListener('focusin', outside); document.removeEventListener('keydown', escape) }
  }, [field])
  function close() { restoreFocus.current = true; setField(null); setError(''); setConflict(false) }
  function open(next: Field, button: HTMLButtonElement) {
    if (busy || isContent(field)) return
    trigger.current = button; setField(field === next ? null : next); setError(''); setNotice(''); setQuery(''); setConflict(false)
    setDate(task.dueDate || '')
  }
  function editContent(next: Content, button: HTMLButtonElement) {
    if (busy || isContent(field)) return
    trigger.current = button; setField(next); setDraft(task[next] || ''); setError(''); setNotice(''); setConflict(false)
  }
  async function save(patch: Partial<TaskRequest>) {
    if (flight.current || conflict) return
    flight.current = true; setBusy(true); setError(''); setNotice('')
    try {
      const saved = await updateTask(task.id, { title: task.title, description: task.description || '', descriptionDocument: task.descriptionDocument, status: task.status, priority: task.priority, dueDate: task.dueDate, projectId: task.projectId, videoConferenceUrl: task.videoConferenceUrl, fileUrl: task.fileUrl, locationUrl: task.locationUrl, taskVersion: task.taskVersion, ...patch })
      onSaved(saved)
      close(); setNotice('Изменения сохранены.')
    } catch (failure) {
      const stale = isAxiosError(failure) && failure.response?.status === 409
      setConflict(stale)
      setError(stale
        ? 'Задача изменилась в другом окне. Обнови карточку и проверь изменения перед сохранением.'
        : 'Не удалось сохранить изменение. Повтори попытку.')
    } finally { flight.current = false; setBusy(false) }
  }
  async function reload() {
    if (flight.current) return
    flight.current = true; setBusy(true)
    try { onSaved(await getTaskById(task.id)); if (!isContent(field)) close(); setConflict(false); setError(''); setNotice(isContent(field) ? 'Карточка обновлена. Черновик сохранён. Проверь изменения перед сохранением.' : 'Карточка обновлена. Проверь значения перед изменением.') }
    catch { setError('Не удалось обновить карточку.') }
    finally { flight.current = false; setBusy(false) }
  }
  const control = (key: Property, label: string, value: React.ReactNode) => <button type="button" className={`detail-value ${key === 'priority' ? `detail-priority--${task.priority.toLowerCase()}` : key === 'status' ? 'detail-value--status' : ''}`} title={typeof value === 'string' ? value : undefined} aria-label={`Изменить: ${label}`} aria-expanded={field === key} disabled={busy || isContent(field) || (catalogsLoading && key === 'projectId')} onClick={event => open(key, event.currentTarget)}><span className="detail-value-text">{value}</span><span aria-hidden="true">⌄</span></button>
  const picker = (key: Property) => field === key && <div className="detail-picker" role="group" aria-label={`Выбор: ${key}`} onKeyDown={event => { if (event.key === 'Escape' && !busy) { event.stopPropagation(); close() } }}>
    {key === 'dueDate' && <><DateInput value={date} onChange={setDate} label="Новый срок" /><div className="detail-picker-actions"><button type="button" disabled={busy} onClick={() => void save({ dueDate: null })}>Без срока</button><button type="button" disabled={busy || !date} onClick={() => void save({ dueDate: date })}>Применить</button></div></>}
    {(key === 'priority' || key === 'status') && <div role="listbox" aria-label={key === 'priority' ? 'Новый приоритет' : 'Новый статус'} className="detail-choice-list">{Object.entries(key === 'priority' ? priorities : statuses).map(([id, name]) => <button autoFocus={task[key] === id} type="button" role="option" aria-selected={task[key] === id} className={key === 'priority' ? `detail-priority--${id.toLowerCase()}` : ''} disabled={busy} key={id} onClick={() => void save({ [key]: id })}>{name}{task[key] === id ? ' ✓' : ''}</button>)}</div>}
    {key === 'projectId' && <><input autoFocus aria-label="Найти проект" placeholder="Найти проект" value={query} onChange={event => setQuery(event.target.value)} /><div className="detail-options"><button type="button" disabled={busy} onClick={() => void save({ projectId: null })}>Без проекта</button>{projects.filter(project => project.name.toLowerCase().includes(query.toLowerCase())).map(project => <button type="button" disabled={busy} key={project.id} onClick={() => void save({ projectId: project.id })}>{project.name}{task.projectId === project.id ? ' ✓' : ''}</button>)}</div></>}
    <button type="button" className="detail-picker-close" disabled={busy} onClick={close}>Отмена</button>
  </div>
  const pencil = (key: Content, label: string) => <button type="button" className="detail-edit" aria-label={`Изменить: ${label}`} title={`Изменить: ${label}`} disabled={busy || isContent(field)} onClick={event => editContent(key, event.currentTarget)}><UiIcon name="edit" /></button>
  const editor = (key: Content, label: string) => field === key && key !== 'description' && <form className="detail-inline-editor" aria-label={`Редактирование: ${label}`} onSubmit={event => { event.preventDefault(); void save({ [key]: draft.trim() }) }}>
    <HttpUrlInput placeholder={key === 'locationUrl' ? 'Ссылка на карту или геопозицию' : undefined} autoFocus disabled={busy} value={draft} label={label} onChange={setDraft} />
    <div className="detail-inline-actions"><button type="submit" disabled={busy || conflict}>{busy ? 'Сохраняем…' : 'Сохранить'}</button><button type="button" disabled={busy} onClick={close}>Отмена</button></div>
  </form>
  const resource = (key: 'videoConferenceUrl' | 'fileUrl' | 'locationUrl', title: string) => {
    const href = task[key] && httpHref(task[key])
    const contents = <><span className="detail-resource-icon" aria-hidden="true"><UiIcon name={key === 'videoConferenceUrl' ? 'video' : key === 'fileUrl' ? 'material' : 'place'} /></span><span className="detail-resource-label"><strong>{title}</strong><small>{href ? new URL(href).hostname : 'Добавить ссылку'}</small></span></>
    return <div className={`detail-resource${field === key ? ' detail-resource--editing' : ''}`}>
      <div className="detail-resource-row">{href ? <a className="detail-resource-link" href={href} target="_blank" rel="noopener noreferrer" aria-label={`Открыть: ${title.toLowerCase()}`}>{contents}</a> : <button type="button" className="detail-resource-empty" disabled={busy || isContent(field)} onClick={event => editContent(key, event.currentTarget)}>{contents}</button>}{pencil(key, title.toLowerCase())}</div>
      {editor(key, title)}
    </div>
  }
  return <article className="collaborative-record">
    {field === 'description' && <Suspense fallback={<p role="status">Загрузка редактора…</p>}><DescriptionEditor title={task.title} text={task.description || ''} document={task.descriptionDocument} busy={busy} error={error} notice={notice} conflict={conflict} onClose={close} onReload={() => void reload()} onSave={(text, document) => void save({ description: text, descriptionDocument: document })} /></Suspense>}
    <nav className="breadcrumbs" aria-label="Путь к задаче"><Link to="/tasks">Задачи</Link><span>/</span><span>{projects.find(project => project.id === task.projectId)?.name || 'Без проекта'}</span></nav>
    <header className="detail-heading"><h1><LinkifiedText text={task.title} /></h1><button type="button" disabled={busy || field !== null} onClick={onEdit}>✎ Изменить задачу</button></header>
    <dl ref={properties} className="detail-properties" aria-label="Параметры задачи">{([['status', 'Статус', statuses[task.status]], ['dueDate', 'Срок', task.dueDate ? task.dueDate.split('-').reverse().join('.') : 'Без срока'], ['priority', 'Приоритет', priorities[task.priority]], ['projectId', 'Проект', projects.find(project => project.id === task.projectId)?.name || 'Без проекта']] as const).map(([key, label, value]) => <div key={key} data-property={key}><dt>{label}</dt><dd>{control(key, label.toLowerCase(), value)}{picker(key)}</dd></div>)}</dl>
    <div className="detail-body"><div className="detail-content"><section className="detail-description-section"><div className="detail-section-heading"><h2>Описание</h2>{pencil('description', 'описание')}</div>{task.description || task.descriptionDocument ? <DescriptionView text={task.description} document={task.descriptionDocument} /> : <button type="button" className="detail-empty-action" disabled={busy || isContent(field)} onClick={event => editContent('description', event.currentTarget)}>Добавить описание</button>}</section>
    {field !== 'description' && busy && <p role="status">Сохраняем…</p>}{field !== 'description' && notice && <p role="status" className="detail-notice">{notice}</p>}{field !== 'description' && error && <div role="alert" className="detail-error"><p>{error}</p><button type="button" disabled={busy} onClick={() => void reload()}>Обновить карточку</button></div>}
    <section className="detail-resources" aria-label="Ресурсы задачи">{resource('videoConferenceUrl', 'Видеоконференция')}{resource('fileUrl', 'Материал')}{resource('locationUrl', 'Место')}</section>
    </div><TaskParticipants taskId={task.id} /></div>
  </article>
}
