import { emailDeliveryAvailable } from '../emailDelivery'
import SharedTasks from '../components/SharedTasks'
import TaskParticipants from '../components/TaskParticipants'
import LinkifiedText from '../components/LinkifiedText'
import HttpUrlInput from '../components/HttpUrlInput'
import DateInput from '../components/DateInput'
import UiIcon from '../components/UiIcon'
import TaskRecord from '../components/TaskRecord'
import ActionMenu from '../components/ActionMenu'
import { useCallback, useEffect, useId, useRef, useState } from 'react'
import { useLocation, useOutletContext, useSearchParams } from 'react-router-dom'
import { isAxiosError } from 'axios'
import { useAuth } from '../hooks/useAuth'
import { getProjects } from '../api/projects'
import { getTags } from '../api/tags'
import {
  addTagToTask,
  getTaskTags,
  removeTagFromTask,
} from '../api/taskTags'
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
import type { Tag } from '../types/tag'

const statusLabels: Record<TaskStatus, string> = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorityLabels: Record<TaskPriority, string> = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }

const emptyForm: TaskRequest = {
  title: '',
  description: '',
  videoConferenceUrl: '',
  fileUrl: '',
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
  const [editorOpen, setEditorOpen] = useState(() => searchParams.get('create') === '1')
  const [editorDirty, setEditorDirty] = useState(false)
  const [tasks, setTasks] = useState<Task[]>([])
  const [projects, setProjects] = useState<Project[]>([])
  const [tags, setTags] = useState<Tag[]>([])
  const [selectedTagIds, setSelectedTagIds] = useState<number[]>([])
  const [form, setForm] = useState<TaskRequest>(() => {
    const date = searchParams.get('dueDateFrom')
    return searchParams.get('create') === '1' && date === searchParams.get('dueDateTo') && /^\d{4}-\d{2}-\d{2}$/.test(date ?? '') ? { ...emptyForm, dueDate: date } : emptyForm
  })
  const [participantInput, setParticipantInput] = useState('')
  const [editingId, setEditingId] = useState<number | null>(null)
  const [editingTaskVersion, setEditingTaskVersion] = useState<number | null>(null)

  const [search, setSearch] = useState(() => searchParams.get('search') ?? '')
  const [status, setStatus] = useState<TaskStatus | ''>('')
  const [priority, setPriority] = useState<TaskPriority | ''>('')
  const [projectId, setProjectId] = useState('')
  const [tagId, setTagId] = useState('')
  const [dueDateFrom, setDueDateFrom] = useState(() => searchParams.get('dueDateFrom') ?? '')
  const [dueDateTo, setDueDateTo] = useState(() => searchParams.get('dueDateTo') ?? '')
  const invalidDueDateRange = Boolean(dueDateFrom && dueDateTo && dueDateFrom > dueDateTo)

  const [loading, setLoading] = useState(true)
  const [projectsLoading, setProjectsLoading] = useState(true)
  const [tagsLoading, setTagsLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const saveInFlight = useRef(false)
  const [pendingTagTaskId, setPendingTagTaskId] = useState<number | null>(null)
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
        ...(tagId ? { tagId: Number(tagId) } : {}),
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
  }, [status, priority, projectId, tagId, dueDateFrom, dueDateTo, invalidDueDateRange, detailTask])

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

    const loadTags = async () => {
      try {
        setTagsLoading(true)
        const data = await getTags()
        setTags(data)
      } catch {
        setError('Не удалось загрузить теги.')
      } finally {
        setTagsLoading(false)
      }
    }

    void loadProjects()
    void loadTags()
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

  const handleSubmit = async (event?: FormEvent<HTMLFormElement>) => {
    event?.preventDefault()
    if (saveInFlight.current) return

    if (!form.title.trim()) {
      setError('Укажи название задачи.')
      return
    }

    const participantEmails = participantInput.split(/[,;\s]+/).filter(Boolean)
    if (editingId === null && participantEmails.length) {
      const emailCheck = document.createElement('input')
      emailCheck.type = 'email'
      if (participantEmails.length > 20 || participantEmails.some(email => {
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
    let taskId = pendingTagTaskId ?? editingId
    let fieldsSaved = pendingTagTaskId !== null

    try {
      const request: TaskRequest = {
        ...form,
        title: form.title.trim(),
        description: form.description.trim(),
        videoConferenceUrl: form.videoConferenceUrl?.trim() ?? '',
        fileUrl: form.fileUrl?.trim() ?? '',
        dueDate: form.dueDate || null,
        projectId: form.projectId || null,
        taskVersion: editingId === null
          ? undefined
          : editingTaskVersion ?? undefined,
      }

      if (editingId === null) request.participantEmails = participantEmails
      // Retry only unfinished tag work after a partial save. Repeating the PUT
      // would use a stale version; repeating POST would create a duplicate task.
      if (pendingTagTaskId === null) {
        const savedTask = editingId === null
          ? await createTask(request)
          : await updateTask(editingId, request)
        taskId = savedTask.id
        fieldsSaved = true
        setEditingId(savedTask.id)
        setEditingTaskVersion(savedTask.taskVersion)
      }

      if (taskId !== null) {
        const currentTags = await getTaskTags(taskId)
        const currentTagIds = currentTags.map((tag) => tag.id)

        const tagsToAdd = selectedTagIds.filter(
          (tagId) => !currentTagIds.includes(tagId),
        )

        const tagsToRemove = currentTagIds.filter(
          (tagId) => !selectedTagIds.includes(tagId),
        )

        // Each relation mutation advances the same task's optimistic version.
        // Requests for one task must not race with one another.
        for (const tagId of tagsToAdd) await addTagToTask(taskId, tagId)
        for (const tagId of tagsToRemove) await removeTagFromTask(taskId, tagId)
      }

      if (detailTask) setDetailOverride(await getTaskById(detailTask.id))
      setPendingTagTaskId(null)
      setForm(emptyForm)
      setParticipantInput('')
      setSelectedTagIds([])
      setEditingId(null)
      setEditorOpen(false)
      setEditorDirty(false)
      await loadTasks()
    } catch (error: unknown) {
      if (fieldsSaved && taskId !== null) {
        setPendingTagTaskId(taskId)
        setError('Основные поля задачи сохранены. Не удалось завершить сохранение тегов или обновить карточку. Повтори завершение — сохранённые поля не будут отправлены заново.')
      } else if (isAxiosError(error) && error.response?.status === 409) {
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
    setPendingTagTaskId(null)
    setEditingId(task.id)
    setEditingTaskVersion(task.taskVersion)
    setConflictTaskId(null)
    setError('')

    setForm({
      title: task.title,
      description: task.description ?? '',
      videoConferenceUrl: task.videoConferenceUrl ?? '',
      fileUrl: task.fileUrl ?? '',
      status: task.status,
      priority: task.priority,
      dueDate: task.dueDate,
      projectId: task.projectId,
    })

    setSelectedTagIds(task.tags.map((tag) => tag.id))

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
    setPendingTagTaskId(null)
    setForm(emptyForm)
    setSelectedTagIds([])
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
        videoConferenceUrl: currentTask.videoConferenceUrl ?? '',
        fileUrl: currentTask.fileUrl ?? '',
        status: currentTask.status,
        priority: currentTask.priority,
        dueDate: currentTask.dueDate,
        projectId: currentTask.projectId,
      })
      setSelectedTagIds(currentTask.tags.map((tag) => tag.id))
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
    const partiallySavedId = pendingTagTaskId
    handleReset()
    setEditorDirty(false)
    setEditorOpen(false)
    if (partiallySavedId !== null) {
      if (detailTask) void getTaskById(partiallySavedId).then(setDetailOverride).catch(() => setError('Не удалось обновить карточку. Обнови страницу перед повторным редактированием.'))
      else void loadTasks()
    }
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
    if (!status && !priority && !projectId && !tagId && !dueDateFrom && !dueDateTo) void loadTasks()
    setStatus('')
    setPriority('')
    setProjectId('')
    setTagId('')
    setDueDateFrom('')
    setDueDateTo('')
  }

  return (
    <main className={`tasks-page workspace-page task-workspace${detailTask ? ' task-detail-workspace' : ''}`}>
      {currentDetail && <TaskRecord task={currentDetail} projectName={projects.find((project) => project.id === currentDetail.projectId)?.name} onEdit={() => handleEdit(currentDetail)} />}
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

      {currentDetail && <TaskParticipants taskId={currentDetail.id} />}
      {!dashboard && !detailTask && <SharedTasks />}

      <dialog ref={dialog} className="task-form-section workspace-card task-editor" aria-labelledby={dialogTitle}
        onKeyDown={(event) => {
          if (event.key !== 'Tab') return
          const controls = Array.from(event.currentTarget.querySelectorAll<HTMLElement>(
            'button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), summary, a[href]',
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

        <form inert={pendingTagTaskId !== null} onSubmit={handleSubmit} onChange={() => setEditorDirty(true)}>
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

          <label>
            Описание
            <textarea
              value={form.description}
              onChange={(event) =>
                setForm({
                  ...form,
                  description: event.target.value,
                })
              }
              rows={4}
            />
          </label>

          <label>
            Статус
            <select
              value={form.status}
              onChange={(event) =>
                setForm({
                  ...form,
                  status: event.target.value as TaskStatus,
                })
              }
            >
              <option value="TODO">К выполнению</option>
              <option value="IN_PROGRESS">В работе</option>
              <option value="DONE">Выполнено</option>
            </select>
          </label>

          <label>
            Приоритет
            <select
              value={form.priority}
              onChange={(event) =>
                setForm({
                  ...form,
                  priority: event.target.value as TaskPriority,
                })
              }
            >
              <option value="LOW">Низкий</option>
              <option value="MEDIUM">Средний</option>
              <option value="HIGH">Высокий</option>
            </select>
          </label>

          <label>
            Срок выполнения
            <DateInput label="Срок выполнения" value={form.dueDate ?? ''} onChange={(value) => setForm({ ...form, dueDate: value || null })} />
          </label>

          <label>
            Проект
            <select
              value={form.projectId ?? ''}
              onChange={(event) =>
                setForm({
                  ...form,
                  projectId: event.target.value
                    ? Number(event.target.value)
                    : null,
                })
              }
              disabled={projectsLoading}
            >
              <option value="">
                {projectsLoading
                  ? 'Загрузка проектов…'
                  : 'Без проекта'}
              </option>

              {projects.map((project) => (
                <option key={project.id} value={project.id}>
                  {project.name}
                </option>
              ))}
            </select>
          </label>

          <label className="task-link-field">
            Видеоконференция
            <span><HttpUrlInput value={form.videoConferenceUrl ?? ''} label="Ссылка на видеоконференцию" onChange={value => setForm({ ...form, videoConferenceUrl: value })} />
              <small>Необязательно. Ссылка для подключения к встрече.</small></span>
          </label>
          <label className="task-link-field">
            Файл в хранилище
            <span><HttpUrlInput value={form.fileUrl ?? ''} label="Ссылка на файл" onChange={value => setForm({ ...form, fileUrl: value })} />
              <small>Необязательно. Доступ к файлу настраивается в самом хранилище.</small></span>
          </label>

          {editingId === null && <label className="task-link-field">Участники<span><input type="text" aria-label="Email участников" placeholder="friend@example.com, colleague@example.com" value={participantInput} onChange={event => setParticipantInput(event.target.value)} /><small>До 20 адресов через запятую. Подтверждённые пользователи смогут принять приглашение в разделе «Задачи». {emailDeliveryAvailable ? 'Почтовое уведомление отправляется через очередь.' : 'Почтовая отправка пока не подключена.'}</small></span></label>}
          {editingId !== null && <p className="task-participant-hint">Участниками можно управлять в карточке задачи.</p>}
          <fieldset>
            <legend>Теги</legend>

            {tagsLoading ? (
              <p>Загрузка тегов…</p>
            ) : tags.length === 0 ? (
              <p>Тегов пока нет.</p>
            ) : (
              <details className="tag-selector"><summary>{selectedTagIds.length ? tags.filter((tag) => selectedTagIds.includes(tag.id)).map((tag) => <span className="project-pill" key={tag.id}>{tag.name}</span>) : 'Выбрать теги'}</summary><div className="tag-checkboxes">
                {tags.map((tag) => (
                  <label key={tag.id} className="tag-checkbox">
                    <input
                      type="checkbox"
                      checked={selectedTagIds.includes(tag.id)}
                      onChange={(event) => {
                        setSelectedTagIds((current) =>
                          event.target.checked
                            ? [...current, tag.id]
                            : current.filter(
                                (id) => id !== tag.id,
                              ),
                        )
                      }}
                    />
                    <span>{tag.name}</span>
                  </label>
                ))}
              </div></details>
            )}
          </fieldset>

          <div>
            <button type="submit" disabled={saving}>
              {saving
                ? 'Сохраняем…'
                : editingId === null
                  ? 'Создать задачу'
                  : 'Сохранить'}
            </button>

            <button type="button" onClick={closeEditor} disabled={saving}>Отмена</button>
          </div>
        </form>
        {editorOpen && error && (
        <div className="form-error" role="alert">
          <p>{error}</p>

          {pendingTagTaskId !== null && <button type="button" disabled={saving} onClick={() => void handleSubmit()}>{saving ? 'Завершаем…' : 'Завершить сохранение'}</button>}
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
            <select
              value={status}
              onChange={(event) =>
                setStatus(
                  event.target.value as TaskStatus | ''
                )
              }
            >
              <option value="">Статус</option>
              <option value="TODO">К выполнению</option>
              <option value="IN_PROGRESS">В работе</option>
              <option value="DONE">Выполнено</option>
            </select>
          </label>

          <label>
            <span className="visually-hidden">Приоритет</span>
            <select
              value={priority}
              onChange={(event) =>
                setPriority(
                  event.target.value as TaskPriority | ''
                )
              }
            >
              <option value="">Приоритет</option>
              <option value="LOW">Низкий</option>
              <option value="MEDIUM">Средний</option>
              <option value="HIGH">Высокий</option>
            </select>
          </label>

          <label>
            <span className="visually-hidden">Проект</span>
            <select
              value={projectId}
              onChange={(event) =>
                setProjectId(event.target.value)
              }
              disabled={projectsLoading}
            >
              <option value="">
                {projectsLoading
                  ? 'Загрузка проектов…'
                  : 'Проект'}
              </option>

              {projects.map((project) => (
                <option key={project.id} value={project.id}>
                  {project.name}
                </option>
              ))}
            </select>
          </label>

          <label>
            <span className="visually-hidden">Тег</span>
            <select
              value={tagId}
              onChange={(event) =>
                setTagId(event.target.value)
              }
              disabled={tagsLoading}
            >
              <option value="">
                {tagsLoading ? 'Загрузка тегов…' : 'Теги'}
              </option>

              {tags.map((tag) => (
                <option key={tag.id} value={tag.id}>
                  {tag.name}
                </option>
              ))}
            </select>
          </label>

          <button className="filter-toggle" type="button" aria-expanded={advancedFilters} onClick={() => setAdvancedFilters(!advancedFilters)}><UiIcon name="filter" />Фильтры</button>
          <div className="advanced-filters" hidden={!advancedFilters}>
          <label>
            Срок с
            <input type="date" value={dueDateFrom} onChange={(event) => setDueDateFrom(event.target.value)} />
          </label>
          <label>
            Срок по
            <input type="date" value={dueDateTo} onChange={(event) => setDueDateTo(event.target.value)} />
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
