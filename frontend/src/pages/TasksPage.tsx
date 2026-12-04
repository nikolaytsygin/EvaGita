import { useModalPageLock } from '../hooks/useModalPageLock'
import { emailDeliveryAvailable } from '../emailDelivery'
import SharedTasks from '../components/SharedTasks'
import LinkifiedText from '../components/LinkifiedText'
import HttpUrlInput from '../components/HttpUrlInput'
import DateInput from '../components/DateInput'
import UiIcon from '../components/UiIcon'
import TaskSelect from '../components/TaskSelect'
import '../components/task-composer.css'
import TaskRecord from '../components/TaskRecord'
import DescriptionField from '../components/description/DescriptionField'
import ActionMenu from '../components/ActionMenu'
import { useCallback, useEffect, useId, useRef, useState } from 'react'
import { useLocation, useOutletContext, useSearchParams } from 'react-router-dom'
import { isAxiosError } from 'axios'
import { useAuth } from '../hooks/useAuth'
import { getProjects } from '../api/projects'
import type { FormEvent } from 'react'
import {
  createTask,
  deleteTask,
  getTaskById,
  getTasks,
  searchTasks,
  updateTask,
} from '../api/tasks'
import type {
  Task,
  TaskPriority,
  TaskRequest,
  TaskStatus,
} from '../types/task'
import type { Project } from '../types/project'

const statusLabels: Record<TaskStatus, string> = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorityLabels: Record<TaskPriority, string> = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }

const emptyForm: TaskRequest = {
  title: '',
  description: '',
  descriptionDocument: null,
  videoConferenceUrl: '',
  fileUrl: '',
  locationUrl: '',
  status: 'TODO',
  priority: 'MEDIUM',
  dueDate: null,
  projectId: null,
}

export default function TasksPage({ dashboard = false }: { dashboard?: boolean }) {
  const { key } = useLocation()
  return <TaskWorkspace key={key} dashboard={dashboard} />
}

export function TaskWorkspace({ dashboard, detailTask }: { dashboard: boolean; detailTask?: Task }) {
  const [detailOverride, setDetailOverride] = useState<Task>()
  const currentDetail = detailOverride ?? detailTask
  const { businessDate } = useOutletContext<{ businessDate: string }>()
  const [searchParams, setSearchParams] = useSearchParams()
  const { user } = useAuth()
  const limitKey = `evagita.task-limit.${user?.id}`
  const [limit, setLimit] = useState(() => {
    const stored = localStorage.getItem(limitKey)
    return stored === '10' || stored === '20' || stored === '50' || stored === 'all' ? stored : '20'
  })
  const [advancedFilters, setAdvancedFilters] = useState(false)
  const [groupBy, setGroupBy] = useState('none')
  const dialog = useRef<HTMLDialogElement>(null)
  const dialogTitle = useId()
  const formId = useId()
  const [editorOpen, setEditorOpen] = useState(() => searchParams.get('create') === '1')
  const [editorDirty, setEditorDirty] = useState(false)
  useModalPageLock(editorOpen)
  const [tasks, setTasks] = useState<Task[]>([])
  const [projects, setProjects] = useState<Project[]>([])
  const [form, setForm] = useState<TaskRequest>(() => {
    const date = searchParams.get('dueDateFrom')
    return searchParams.get('create') === '1' && date === searchParams.get('dueDateTo') && /^\d{4}-\d{2}-\d{2}$/.test(date ?? '') ? { ...emptyForm, dueDate: date } : emptyForm
  })
  const [participantInput, setParticipantInput] = useState('')
  const [participantEmails, setParticipantEmails] = useState<string[]>([])
  const [participantError, setParticipantError] = useState('')
  const [editingId, setEditingId] = useState<number | null>(null)
  const [editingTaskVersion, setEditingTaskVersion] = useState<number | null>(null)

  const [search, setSearch] = useState(() => searchParams.get('search') ?? '')
  const [status, setStatus] = useState<TaskStatus | ''>('')
  const [priority, setPriority] = useState<TaskPriority | ''>('')
  const [projectId, setProjectId] = useState('')
  const [dueDateFrom, setDueDateFrom] = useState(() => searchParams.get('dueDateFrom') ?? '')
  const [dueDateTo, setDueDateTo] = useState(() => searchParams.get('dueDateTo') ?? '')
  const invalidDueDateRange = Boolean(dueDateFrom && dueDateTo && dueDateFrom > dueDateTo)

  const [loading, setLoading] = useState(true)
  const [projectsLoading, setProjectsLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const saveInFlight = useRef(false)
  const [reloadingConflict, setReloadingConflict] = useState(false)
  const [conflictTaskId, setConflictTaskId] = useState<number | null>(null)
  const [error, setError] = useState('')
  const searchRef = useRef(search)
  const requestSequence = useRef(0)

  useEffect(() => {
    const element = dialog.current
    if (editorOpen && element && !element.open) {
      element.showModal()
      element.querySelector<HTMLInputElement>('input[type="text"]')?.focus({ preventScroll: true })
    }
    if (!editorOpen && element?.open) element.close()
  }, [editorOpen])

  useEffect(() => {
    searchRef.current = search
  }, [search])

  const loadTasks = useCallback(async () => {
    if (detailTask) { setLoading(false); return }
    const request = ++requestSequence.current
    if (invalidDueDateRange) {
      setTasks([])
      setLoading(false)
      return
    }
    setLoading(true)
    setError('')

    try {
      const filters = {
        ...(status ? { status } : {}),
        ...(priority ? { priority } : {}),
        ...(projectId ? { projectId: Number(projectId) } : {}),
        ...(dueDateFrom ? { dueDateFrom } : {}),
        ...(dueDateTo ? { dueDateTo } : {}),
      }

      const searchText = searchRef.current.trim()
      let data = Object.keys(filters).length === 0 && searchText
        ? await searchTasks(searchText)
        : await getTasks(filters)

      if (searchText) {
        data = data.filter((task) =>
          task.title.toLowerCase().includes(searchText.toLowerCase())
        )
      }

      if (request === requestSequence.current) {
        setTasks(data.sort((first, second) => second.createdAt.localeCompare(first.createdAt) || second.id - first.id))
      }
    } catch {
      if (request === requestSequence.current) setError('Не удалось загрузить задачи.')
    } finally {
      if (request === requestSequence.current) setLoading(false)
    }
  }, [status, priority, projectId, dueDateFrom, dueDateTo, invalidDueDateRange, detailTask])

  useEffect(() => {
    const loadProjects = async () => {
      try {
        setProjectsLoading(true)
        const data = await getProjects()
        setProjects(data)
      } catch {
        setError('Не удалось загрузить проекты.')
      } finally {
        setProjectsLoading(false)
      }
    }

    void loadProjects()
  }, [])

  useEffect(() => {
    const load = async () => {
      await loadTasks()
    }

    void load()
  }, [loadTasks])

  const handleSearch = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    await loadTasks()
  }

  function addParticipants() {
    const incoming = participantInput.split(/[,;\s]+/).filter(Boolean).map(email => email.toLowerCase())
    const all = Array.from(new Set([...participantEmails,...incoming]))
    const check = document.createElement('input'); check.type = 'email'
    if (!incoming.length || all.length > 20 || incoming.some(email => { check.value = email; return email.length > 254 || !check.checkValidity() })) { setParticipantError('Укажи корректный email. Можно добавить до 20 участников.'); return }
    setParticipantEmails(all); setParticipantInput(''); setParticipantError(''); setEditorDirty(true)
  }

  const handleSubmit = async (event?: FormEvent<HTMLFormElement>) => {
    event?.preventDefault()
    if (saveInFlight.current) return

    if (!form.title.trim()) {
      setError('Укажи название задачи.')
      return
    }

    if ((form.descriptionDocument?.length || 0) > 200000 || form.description.length > 100000) { setError('Описание слишком большое. Сократите текст или форматирование.'); return }
    const addresses = Array.from(new Set([...participantEmails, ...participantInput.split(/[,;\s]+/).filter(Boolean)].map(email => email.toLowerCase())))
    if (editingId === null && addresses.length) {
      const emailCheck = document.createElement('input')
      emailCheck.type = 'email'
      if (addresses.length > 20 || addresses.some(email => {
        emailCheck.value = email
        return email.length > 254 || !emailCheck.checkValidity()
      })) {
        setError('Укажи до 20 корректных email-адресов через запятую.')
        return
      }
    }
    saveInFlight.current = true
    setSaving(true)
    setError('')
    setConflictTaskId(null)

    try {
      const request: TaskRequest = {
        ...form,
        title: form.title.trim(),
        description: form.descriptionDocument ? form.description : form.description.trim(),
        videoConferenceUrl: form.videoConferenceUrl?.trim() ?? '',
        fileUrl: form.fileUrl?.trim() ?? '',
        locationUrl: form.locationUrl?.trim() ?? '',
        dueDate: form.dueDate || null,
        projectId: form.projectId || null,
        taskVersion: editingId === null
          ? undefined
          : editingTaskVersion ?? undefined,
      }

      if (editingId === null) request.participantEmails = addresses
      const savedTask = editingId === null
        ? await createTask(request)
        : await updateTask(editingId, request)
      if (detailTask) setDetailOverride(savedTask)
      setForm(emptyForm)
      setParticipantInput('')
      setEditingId(null)
      setEditorOpen(false)
      setEditorDirty(false)
      await loadTasks()
    } catch (error: unknown) {
      if (isAxiosError(error) && error.response?.status === 409) {
        setConflictTaskId(editingId)
        setError(
          'Задача изменена в другом окне. Твой текст сохранён в форме. Загрузи актуальную версию перед повторным сохранением.',
        )
      } else {
        setError('Не удалось сохранить задачу.')
      }
    } finally {
      saveInFlight.current = false
      setSaving(false)
    }
  }

  const handleEdit = (task: Task) => {
    setEditingId(task.id)
    setEditingTaskVersion(task.taskVersion)
    setConflictTaskId(null)
    setError('')

    setForm({
      title: task.title,
      description: task.description ?? '',
      descriptionDocument: task.descriptionDocument ?? null,
      videoConferenceUrl: task.videoConferenceUrl ?? '',
      fileUrl: task.fileUrl ?? '',
      locationUrl: task.locationUrl ?? '',
      status: task.status,
      priority: task.priority,
      dueDate: task.dueDate,
      projectId: task.projectId,
    })


    setEditorDirty(false)
    setEditorOpen(true)
  }

  const editId = searchParams.get('edit')
  useEffect(() => {
    if (!editId || !/^[1-9][0-9]*$/.test(editId)) return
    let active = true
    void getTaskById(Number(editId)).then((task) => {
      if (active) handleEdit(task)
    }).catch(() => {
      if (active) setError('Задача недоступна.')
    })
    return () => { active = false }
  }, [editId])

  const handleDelete = async (id: number) => {
    if (!window.confirm('Удалить эту задачу?')) {
      return
    }

    try {
      await deleteTask(id)

      if (editingId === id) {
        setEditingId(null)
        setEditingTaskVersion(null)
        setConflictTaskId(null)
        setForm(emptyForm)
      }

      await loadTasks()
    } catch {
      setError('Не удалось удалить задачу.')
    }
  }

  const handleReset = () => {
    setForm(emptyForm)
    setParticipantInput(''); setParticipantEmails([]); setParticipantError('')
    setEditingId(null)
    setEditingTaskVersion(null)
    setConflictTaskId(null)
    setError('')
  }

  const handleReloadAfterConflict = async () => {
    if (conflictTaskId === null || editingId !== conflictTaskId) {
      return
    }

    const replaceForm = window.confirm(
      'Загрузить актуальную версию с сервера? Несохранённые изменения в форме будут заменены.',
    )

    if (!replaceForm) {
      return
    }

    setReloadingConflict(true)

    try {
      const currentTask = await getTaskById(conflictTaskId)

      setForm({
        title: currentTask.title,
        description: currentTask.description ?? '',
        descriptionDocument: currentTask.descriptionDocument ?? null,
        videoConferenceUrl: currentTask.videoConferenceUrl ?? '',
        fileUrl: currentTask.fileUrl ?? '',
        locationUrl: currentTask.locationUrl ?? '',
        status: currentTask.status,
        priority: currentTask.priority,
        dueDate: currentTask.dueDate,
        projectId: currentTask.projectId,
      })
      setEditingTaskVersion(currentTask.taskVersion)
      setConflictTaskId(null)
      setError('Актуальная версия загружена. Проверь её и сохрани изменения.')
    } catch {
      setError('Не удалось загрузить актуальную версию задачи.')
    } finally {
      setReloadingConflict(false)
    }
  }

  const closeEditor = () => {
    if (saving || (editorDirty && !window.confirm('Закрыть форму и потерять несохранённые изменения?'))) return
    handleReset()
    setEditorDirty(false)
    setEditorOpen(false)
  }

  const visibleTasks = limit === 'all' ? tasks : tasks.slice(0, Number(limit))
  const groups = new Map<string, Task[]>()
  for (const task of visibleTasks) {
    const label = groupBy === 'status' ? statusLabels[task.status]
      : groupBy === 'dueDate' ? task.dueDate ?? 'Без срока' : ''
    const group = groups.get(label)
    if (group) group.push(task)
    else groups.set(label, [task])
  }

  const clearFilters = () => {
    if (searchParams.has('dueDateFrom') || searchParams.has('dueDateTo') || searchParams.has('search')) {
      const params = new URLSearchParams(searchParams)
      params.delete('dueDateFrom')
      params.delete('dueDateTo')
      params.delete('search')
      setSearchParams(params, { replace: true })
      return
    }
    searchRef.current = ''
    setSearch('')
    if (!status && !priority && !projectId && !dueDateFrom && !dueDateTo) void loadTasks()
    setStatus('')
    setPriority('')
    setProjectId('')
    setDueDateFrom('')
    setDueDateTo('')
  }

  return (
    <main className={`tasks-page workspace-page task-workspace${detailTask ? ' task-detail-workspace' : ''}`}>
      {currentDetail && <TaskRecord task={currentDetail} projects={projects} catalogsLoading={projectsLoading} onSaved={setDetailOverride} onEdit={() => handleEdit(currentDetail)} />}
      {!detailTask && (
      <header className="page-hero">
        <div><h1>{dashboard ? 'Обзор' : 'Задачи'}</h1><p>Управление задачами и сроками</p></div>
        <button type="button" className="primary-action" onClick={() => {
          handleReset()
          setParticipantInput('')
          setEditorDirty(false)
          setEditorOpen(true)
        }}>+ Новая задача</button>
      </header>)}

      {!dashboard && !detailTask && <SharedTasks />}

      <dialog ref={dialog} className="task-form-section workspace-card task-editor task-composer" aria-labelledby={dialogTitle}
        onKeyDown={(event) => {
          if (event.key !== 'Tab') return
          const controls = Array.from(event.currentTarget.querySelectorAll<HTMLElement>(
            'button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [contenteditable=true], summary, a[href]',
          )).filter(control => control.getClientRects().length > 0 && !control.closest('[inert]'))
          const first = controls[0], last = controls.at(-1)
          if (event.shiftKey && document.activeElement === first) {
            event.preventDefault()
            last?.focus()
          } else if (!event.shiftKey && document.activeElement === last) {
            event.preventDefault()
            first?.focus()
          }
        }}
        onCancel={(event) => { event.preventDefault(); closeEditor() }}>
        <button className="editor-close" type="button" aria-label="Закрыть редактор задачи" onClick={closeEditor}>×</button>
        <h2 id={dialogTitle}>
          {editingId === null ? 'Создать задачу' : 'Редактирование задачи'}
        </h2>

        <form id={formId} onSubmit={handleSubmit} onChange={() => setEditorDirty(true)}>
          <label>
            Название
            <input
              type="text"
              value={form.title}
              onChange={(event) =>
                setForm({
                  ...form,
                  title: event.target.value,
                })
              }
              required
            />
          </label>

          {editorOpen && <DescriptionField key={`${editingId}-${editingTaskVersion}`} title={form.title} text={form.description} document={form.descriptionDocument} onChange={(description, descriptionDocument) => { setForm({ ...form, description, descriptionDocument }); setEditorDirty(true) }} />}

          <div className="composer-properties">
            <div><span className="composer-label">Статус</span><TaskSelect label="Статус" value={form.status} options={Object.entries(statusLabels).map(([value,label]) => ({value,label}))} onChange={value => { setForm({...form,status:value as TaskStatus}); setEditorDirty(true) }} /></div>
            <div><span className="composer-label">Приоритет</span><TaskSelect label="Приоритет" value={form.priority} options={Object.entries(priorityLabels).map(([value,label]) => ({value,label,tone:`detail-priority--${value.toLowerCase()}`}))} onChange={value => { setForm({...form,priority:value as TaskPriority}); setEditorDirty(true) }} /></div>
            <div><span className="composer-label">Срок выполнения</span><DateInput label="Срок выполнения" value={form.dueDate ?? ''} onChange={value => { setForm({...form,dueDate:value || null}); setEditorDirty(true) }} /></div>
            <div><span className="composer-label">Проект</span><TaskSelect label="Проект" search disabled={projectsLoading} value={String(form.projectId ?? '')} options={[{value:'',label:'Без проекта'},...projects.map(p => ({value:String(p.id),label:p.name}))]} onChange={value => { setForm({...form,projectId:value ? Number(value) : null}); setEditorDirty(true) }} /></div>
          </div>
          <div className="composer-resources">
          <label className="task-link-field">
            <span className="task-resource-label"><UiIcon name="video" />Видеоконференция</span>
            <span><HttpUrlInput value={form.videoConferenceUrl ?? ''} label="Ссылка на видеоконференцию" onChange={value => setForm({ ...form, videoConferenceUrl: value })} />
              <small>Необязательно. Ссылка для подключения к встрече.</small></span>
          </label>
          <label className="task-link-field">
            <span className="task-resource-label"><UiIcon name="material" />Материал</span>
            <span><HttpUrlInput value={form.fileUrl ?? ''} label="Ссылка на материал" onChange={value => setForm({ ...form, fileUrl: value })} />
              <small>Необязательно. Доступ к файлу настраивается в самом хранилище.</small></span>
          </label>

          <label className="task-link-field">
            <span className="task-resource-label"><UiIcon name="place" />Место</span>
            <span><HttpUrlInput value={form.locationUrl ?? ''} label="Ссылка на место" placeholder="Ссылка на карту или геопозицию" onChange={value => setForm({ ...form, locationUrl: value })} />
              <small>Необязательно. Ссылка на карту или геопозицию.</small></span>
          </label>

          </div>
          {editingId === null && <section className="composer-participants" aria-label="Участники"><span className="composer-label">Участники</span><div className="composer-invite-input"><input type="text" aria-label="Email участников" placeholder="Добавить участника по email" value={participantInput} onChange={event => { setParticipantInput(event.target.value); setParticipantError('') }} onKeyDown={event => { if(event.key === 'Enter') { event.preventDefault(); addParticipants() } }} /><button type="button" onClick={addParticipants}>Добавить</button></div>{participantError && <p role="alert">{participantError}</p>}<ul className="composer-invite-list">{participantEmails.map(email => <li key={email}><span className="participant-avatar" aria-hidden="true">{email.slice(0,2).toUpperCase()}</span><div><strong>{email}</strong><small>Приглашение подготовлено</small></div><button type="button" aria-label={`Убрать приглашение: ${email}`} onClick={() => { setParticipantEmails(participantEmails.filter(value => value !== email)); setEditorDirty(true) }}>×</button></li>)}</ul><small>До 20 адресов. Приглашения будут отправлены после создания задачи.{!emailDeliveryAvailable && ' Почтовая отправка пока не подключена.'}</small></section>}
          {editingId !== null && <p className="task-participant-hint">Участниками можно управлять в карточке задачи.</p>}


        </form>
          <div className="composer-actions">
            <button type="submit" form={formId} disabled={saving}>
              {saving
                ? 'Сохраняем…'
                : editingId === null
                  ? 'Создать задачу'
                  : 'Сохранить'}
            </button>

            <button type="button" onClick={closeEditor} disabled={saving}>Отмена</button>
          </div>
        {editorOpen && error && (
        <div className="form-error" role="alert">
          <p>{error}</p>

          {conflictTaskId !== null && (
            <button
              type="button"
              onClick={() => void handleReloadAfterConflict()}
              disabled={reloadingConflict}
            >
              {reloadingConflict
                ? 'Загрузка актуальной версии…'
                : 'Загрузить актуальную версию'}
            </button>
          )}
        </div>
      )}
      </dialog>

      {!detailTask && <>
      <section className="task-filters workspace-card">
        <h2 className="visually-hidden">Поиск и фильтры</h2>

        <form className="compact-filters" onSubmit={handleSearch}>
          <label>
            <span className="visually-hidden">Название задачи</span>
            <input
              type="search"
              value={search}
              onChange={(event) =>
                setSearch(event.target.value)
              }
              placeholder="⌕  Найти задачу"
            />
          </label>

          <label>
            <span className="visually-hidden">Статус</span>
            <TaskSelect label="Статус" value={status} onChange={value => setStatus(value as TaskStatus | '')} options={[{value:'',label:'Статус'},...Object.entries(statusLabels).map(([value,label]) => ({value,label}))]} />
          </label>

          <label>
            <span className="visually-hidden">Приоритет</span>
            <TaskSelect label="Приоритет" value={priority} onChange={value => setPriority(value as TaskPriority | '')} options={[{value:'',label:'Приоритет'},...Object.entries(priorityLabels).map(([value,label]) => ({value,label,tone:`detail-priority--${value.toLowerCase()}`}))]} />
          </label>

          <label>
            <span className="visually-hidden">Проект</span>
            <TaskSelect label="Проект" search value={projectId} onChange={setProjectId} options={[{value:'',label:'Проект'},...projects.map(p => ({value:String(p.id),label:p.name}))]} />
          </label>



          <button className="filter-toggle" type="button" aria-expanded={advancedFilters} onClick={() => setAdvancedFilters(!advancedFilters)}><UiIcon name="filter" />Фильтры</button>
          <div className="advanced-filters" hidden={!advancedFilters}>
          <label>
            Срок с
            <DateInput label="Срок с" value={dueDateFrom} onChange={setDueDateFrom} />
          </label>
          <label>
            Срок по
            <DateInput label="Срок по" value={dueDateTo} onChange={setDueDateTo} />
          </label>
          <div>
            <button type="submit" disabled={invalidDueDateRange}>Найти</button>

            <button
              type="button"
              onClick={clearFilters}
            >
              Сбросить фильтры
            </button>
          </div>
          </div>
        </form>
      </section>

      {(dueDateFrom || dueDateTo) && <div className="applied-filters"><button type="button" className="date-filter-chip" onClick={clearFilters} aria-label="Сбросить фильтр срока">Срок: {[dueDateFrom, dueDateTo === dueDateFrom ? '' : dueDateTo].filter(Boolean).map((date) => date.split('-').reverse().join('.')).join(' — ')} <span aria-hidden="true">×</span></button></div>}
      {invalidDueDateRange && <p role="alert">Начало диапазона срока должно быть раньше окончания или совпадать с ним.</p>}
      {!editorOpen && error && <p role="alert" className="form-error">{error}</p>}

      <section className="tasks-list workspace-list">
        <h2 className="visually-hidden">Ваши задачи</h2>
        <div className="task-column-head" aria-hidden="true"><span>Задача</span><span>Статус</span><span>Приоритет</span><span>Срок</span></div>
        <div className="task-list-scroll" role="region" aria-label="Список задач" tabIndex={0} aria-busy={loading}>
          {loading ? <p role="status">Загрузка задач…</p> : tasks.length === 0 && !error && !invalidDueDateRange ? <p>Задач пока нет.</p> : null}
          {!loading && Array.from(groups, ([label, group]) => {
            const rows = group.map((task) => (
              <article className={`task-row task-card--${task.status.toLowerCase()}`} key={task.id}>
                <div className="task-title-cell">
                  <h3><LinkifiedText text={task.title} textHref={`/tasks/${task.id}`} /></h3>
                  {task.projectId !== null && <span className="project-pill">Проект: <LinkifiedText text={projects.find((project) => project.id === task.projectId)?.name ?? `#${task.projectId}`} /></span>}
                </div>
                <span className={`status-badge status-badge--${task.status.toLowerCase()}`}>{statusLabels[task.status]}</span>
                <span className={`priority-label priority-label--${task.priority.toLowerCase()}`}><i aria-hidden="true" />{priorityLabels[task.priority]}</span>
                <span className={businessDate && task.dueDate && task.dueDate < businessDate && task.status !== 'DONE' ? 'task-date task-overdue' : 'task-date'} title={businessDate && task.dueDate && task.dueDate < businessDate && task.status !== 'DONE' ? 'Просрочена' : undefined}>{task.dueDate ? task.dueDate.split('-').reverse().join('.') : 'Без срока'}</span>
                <ActionMenu label={`Действия задачи «${task.title}»`} trigger="⋯">
                  <button type="button" onClick={() => handleEdit(task)}>Изменить</button>
                  <button type="button" onClick={() => void handleDelete(task.id)}>Удалить</button>
                </ActionMenu>
              </article>
            ))
            return label ? (
              <details key={label} open>
                <summary>{label} ({group.length})</summary>
                {rows}
              </details>
            ) : rows
          })}
        </div>
        <div className="task-list-controls">
          <p className="task-result-count">Показано {visibleTasks.length} задач</p>
          <label><span className="visually-hidden">Группировка</span>
            <select value={groupBy} onChange={(event) => setGroupBy(event.target.value)}>
              <option value="none">Группировка: Нет</option>
              <option value="status">Группировка: Статус</option>
              <option value="dueDate">Группировка: Срок</option>
            </select>
          </label>
          <label><span className="visually-hidden">Количество задач</span>
            <select value={limit} onChange={(event) => {
              const value = event.target.value
              setLimit(value)
              localStorage.setItem(limitKey, value)
            }}>
              <option value="10">Показывать: 10</option><option value="20">Показывать: 20</option>
              <option value="50">Показывать: 50</option><option value="all">Показывать: Все</option>
            </select>
          </label>
        </div>

      </section>
      </>}
    </main>
  )
}
