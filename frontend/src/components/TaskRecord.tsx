import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { isAxiosError } from 'axios'
import { Link } from 'react-router-dom'
import LinkifiedText from './LinkifiedText'
import DateInput from './DateInput'
import TaskSelect from './TaskSelect'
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
import './compact-sharing.css'
const statuses = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorities = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }
type Property = 'dueDate' | 'priority' | 'projectId' | 'status'
type Content = 'description' | 'videoConferenceUrl' | 'fileUrl' | 'locationUrl'
type Field = Property | Content
const isContent = (field: Field | null): field is Content => field === 'description' || field === 'videoConferenceUrl' || field === 'fileUrl' || field === 'locationUrl'
export default function TaskRecord({ task, projects, catalogsLoading, onEdit, onSaved }: { task: Task; projects: Project[]; catalogsLoading: boolean; onEdit: () => void; onSaved: (task: Task) => void }) {
  const [field, setField] = useState<Field | null>(null)
  const [draft, setDraft] = useState('')
  const [conflict, setConflict] = useState(false)
  const [busy, setBusy] = useState(false)
  const flight = useRef(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const trigger = useRef<HTMLButtonElement | null>(null)
  const restoreFocus = useRef(false)
  useEffect(() => { if (field === null && !busy && restoreFocus.current) { restoreFocus.current = false; trigger.current?.focus() } }, [field, busy])
  function close() { restoreFocus.current = true; setField(null); setError(''); setConflict(false) }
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
  const control = (key: Property, label: string) => key === 'dueDate'
    ? <DateInput label={`Изменить: ${label}`} disabled={busy || isContent(field)} value={task.dueDate || ''} onChange={value => void save({ dueDate: value || null })} />
    : <TaskSelect label={`Изменить: ${label}`} disabled={busy || isContent(field) || (catalogsLoading && key === 'projectId')} search={key === 'projectId'} value={String(task[key] ?? '')} options={key === 'projectId' ? [{value:'',label:'Без проекта'},...projects.map(p => ({value:String(p.id),label:p.name}))] : Object.entries(key === 'priority' ? priorities : statuses).map(([value,label]) => ({value,label,tone:key === 'priority' ? `detail-priority--${value.toLowerCase()}` : ''}))} onChange={value => void save({[key]:key === 'projectId' ? value ? Number(value) : null : value})} />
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
    <header className="detail-heading"><h1><LinkifiedText text={task.title} /></h1><button type="button" disabled={busy || field !== null} onClick={onEdit}><UiIcon name="edit" />Изменить задачу</button></header>

    <div className="detail-body"><div className="detail-content"><section className="detail-description-section"><div className="detail-section-heading"><h2>Описание</h2>{pencil('description', 'описание')}</div>{task.description || task.descriptionDocument ? <DescriptionView text={task.description} document={task.descriptionDocument} /> : <button type="button" className="detail-empty-action" disabled={busy || isContent(field)} onClick={event => editContent('description', event.currentTarget)}>Добавить описание</button>}</section>
    <dl className="detail-properties" aria-label="Параметры задачи">{([['status','Статус'],['priority','Приоритет'],['dueDate','Срок выполнения'],['projectId','Проект']] as const).map(([key,label]) => <div key={key} data-property={key}><dt>{label}</dt><dd>{control(key,key === 'dueDate' ? 'срок' : label.toLowerCase())}</dd></div>)}</dl>
    {field !== 'description' && busy && <p role="status">Сохраняем…</p>}{field !== 'description' && notice && <p role="status" className="detail-notice">{notice}</p>}{field !== 'description' && error && <div role="alert" className="detail-error"><p>{error}</p><button type="button" disabled={busy} onClick={() => void reload()}>Обновить карточку</button></div>}
    <section className="detail-resources" aria-label="Ресурсы задачи">{resource('videoConferenceUrl', 'Видеоконференция')}{resource('fileUrl', 'Материал')}{resource('locationUrl', 'Место')}</section>
    </div><TaskParticipants taskId={task.id} /></div>
  </article>
}
