import { useCallback, useEffect, useId, useRef, useState } from 'react'
import { Link, useLocation, useOutletContext, useSearchParams } from 'react-router-dom'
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
  status: 'TODO',
  priority: 'MEDIUM',
  dueDate: null,
  projectId: null,
}

export default function TasksPage({ dashboard = false }: { dashboard?: boolean }) {
  const { key } = useLocation()
  return <TaskWorkspace key={key} dashboard={dashboard} />
}

function TaskWorkspace({ dashboard }: { dashboard: boolean }) {
  const { businessDate } = useOutletContext<{ businessDate: string }>()
  const [searchParams, setSearchParams] = useSearchParams()
  const { user } = useAuth()
  const limitKey = `evagita.task-limit.${user?.id}`
  const [limit, setLimit] = useState(() => {
    const stored = localStorage.getItem(limitKey)
    return stored === '10' || stored === '20' || stored === '50' || stored === 'all' ? stored : '20'
  })
  const [groupBy, setGroupBy] = useState('none')
  const dialog = useRef<HTMLDialogElement>(null)
  const dialogTitle = useId()
  const [editorOpen, setEditorOpen] = useState(() => searchParams.get('create') === '1')
  const [editorDirty, setEditorDirty] = useState(false)
  const [tasks, setTasks] = useState<Task[]>([])
  const [projects, setProjects] = useState<Project[]>([])
  const [tags, setTags] = useState<Tag[]>([])
  const [selectedTagIds, setSelectedTagIds] = useState<number[]>([])
  const [form, setForm] = useState<TaskRequest>(emptyForm)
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
  const [reloadingConflict, setReloadingConflict] = useState(false)
  const [conflictTaskId, setConflictTaskId] = useState<number | null>(null)
  const [error, setError] = useState('')
  const searchRef = useRef(search)
  const requestSequence = useRef(0)

  useEffect(() => {
    const element = dialog.current
    if (editorOpen && element && !element.open) element.showModal()
    if (!editorOpen && element?.open) element.close()
  }, [editorOpen])

  useEffect(() => {
    searchRef.current = search
  }, [search])

  const loadTasks = useCallback(async () => {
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
  }, [status, priority, projectId, tagId, dueDateFrom, dueDateTo, invalidDueDateRange])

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

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()

    if (!form.title.trim()) {
      setError('Укажи название задачи.')
      return
    }

    setSaving(true)
    setError('')
    setConflictTaskId(null)

    try {
      const request: TaskRequest = {
        ...form,
        title: form.title.trim(),
        description: form.description.trim(),
        dueDate: form.dueDate || null,
        projectId: form.projectId || null,
        taskVersion: editingId === null
          ? undefined
          : editingTaskVersion ?? undefined,
      }

      let taskId = editingId

      if (editingId === null) {
        const createdTask = await createTask(request)
        taskId = createdTask.id
      } else {
        await updateTask(editingId, request)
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

        await Promise.all([
          ...tagsToAdd.map((tagId) =>
            addTagToTask(taskId!, tagId),
          ),
          ...tagsToRemove.map((tagId) =>
            removeTagFromTask(taskId!, tagId),
          ),
        ])
      }

      setForm(emptyForm)
      setSelectedTagIds([])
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
    if (!status && !priority && !projectId && !tagId && !dueDateFrom && !dueDateTo) void loadTasks()
    setStatus('')
    setPriority('')
    setProjectId('')
    setTagId('')
    setDueDateFrom('')
    setDueDateTo('')
  }

  return (
    <main className="tasks-page workspace-page task-workspace">
      <header className="page-hero">
        <h1>{dashboard ? 'Обзор' : 'Задачи'}</h1>
        <button type="button" className="primary-action" onClick={() => {
          handleReset()
          setEditorDirty(false)
          setEditorOpen(true)
        }}>+ Новая задача</button>
      </header>

      <dialog ref={dialog} className="task-form-section workspace-card task-editor" aria-labelledby={dialogTitle}
        onCancel={(event) => { event.preventDefault(); closeEditor() }}>
        <h2 id={dialogTitle}>
          {editingId === null ? 'Создать задачу' : 'Редактирование задачи'}
        </h2>

        <form onSubmit={handleSubmit} onChange={() => setEditorDirty(true)}>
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
            <input
              type="date"
              value={form.dueDate ?? ''}
              onChange={(event) =>
                setForm({
                  ...form,
                  dueDate: event.target.value || null,
                })
              }
            />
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

          <fieldset>
            <legend>Теги</legend>

            {tagsLoading ? (
              <p>Загрузка тегов…</p>
            ) : tags.length === 0 ? (
              <p>Тегов пока нет.</p>
            ) : (
              <div className="tag-checkboxes">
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
              </div>
            )}
          </fieldset>

          <div>
            <button type="submit" disabled={saving}>
              {saving
                ? 'Сохраняем…'
                : editingId === null
                  ? 'Создать задачу'
                  : 'Сохранить изменения задачи'}
            </button>

            <button type="button" onClick={closeEditor} disabled={saving}>Отмена</button>
          </div>
        </form>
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

      <section className="task-filters workspace-card">
        <h2>Поиск и фильтры</h2>

        <form onSubmit={handleSearch}>
          <label>
            Название задачи
            <input
              type="search"
              value={search}
              onChange={(event) =>
                setSearch(event.target.value)
              }
              placeholder="Введите название задачи"
            />
          </label>

          <label>
            Статус
            <select
              value={status}
              onChange={(event) =>
                setStatus(
                  event.target.value as TaskStatus | ''
                )
              }
            >
              <option value="">Все статусы</option>
              <option value="TODO">К выполнению</option>
              <option value="IN_PROGRESS">В работе</option>
              <option value="DONE">Выполнено</option>
            </select>
          </label>

          <label>
            Приоритет
            <select
              value={priority}
              onChange={(event) =>
                setPriority(
                  event.target.value as TaskPriority | ''
                )
              }
            >
              <option value="">Все приоритеты</option>
              <option value="LOW">Низкий</option>
              <option value="MEDIUM">Средний</option>
              <option value="HIGH">Высокий</option>
            </select>
          </label>

          <label>
            Проект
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
                  : 'Все проекты'}
              </option>

              {projects.map((project) => (
                <option key={project.id} value={project.id}>
                  {project.name}
                </option>
              ))}
            </select>
          </label>

          <label>
            Тег
            <select
              value={tagId}
              onChange={(event) =>
                setTagId(event.target.value)
              }
              disabled={tagsLoading}
            >
              <option value="">
                {tagsLoading ? 'Загрузка тегов…' : 'Все теги'}
              </option>

              {tags.map((tag) => (
                <option key={tag.id} value={tag.id}>
                  {tag.name}
                </option>
              ))}
            </select>
          </label>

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
        </form>
      </section>

      {invalidDueDateRange && <p role="alert">Начало диапазона срока должно быть раньше окончания или совпадать с ним.</p>}
      {!editorOpen && error && <p role="alert" className="form-error">{error}</p>}

      <section className="tasks-list workspace-list">
        <div className="task-list-controls">
          <h2>Ваши задачи <span className="list-count">{visibleTasks.length} / {tasks.length}</span></h2>
          <label>Группировка
            <select value={groupBy} onChange={(event) => setGroupBy(event.target.value)}>
              <option value="none">Без группировки</option>
              <option value="status">По статусу</option>
              <option value="dueDate">По сроку</option>
            </select>
          </label>
          <label>Количество задач
            <select value={limit} onChange={(event) => {
              const value = event.target.value
              setLimit(value)
              localStorage.setItem(limitKey, value)
            }}>
              <option value="10">10</option><option value="20">20</option>
              <option value="50">50</option><option value="all">Все</option>
            </select>
          </label>
        </div>

        <div className="task-list-scroll" role="region" aria-label="Список задач" tabIndex={0} aria-busy={loading}>
          {loading ? <p role="status">Загрузка задач…</p> : tasks.length === 0 && !error && !invalidDueDateRange ? <p>Задач пока нет.</p> : null}
          {!loading && Array.from(groups, ([label, group]) => {
            const rows = group.map((task) => (
              <article className={`task-row task-card--${task.status.toLowerCase()} task-card--priority-${task.priority.toLowerCase()}`} key={task.id}>
                <h3><Link to={`/tasks/${task.id}`}>{task.title}</Link></h3>

                {task.description && (
                  <p className="task-description">{task.description}</p>
                )}

                <p>
                  Статус: <strong>{statusLabels[task.status]}</strong>
                </p>

                <p>
                  Приоритет: <strong>{priorityLabels[task.priority]}</strong>
                </p>

                {task.dueDate && (
                  <p className={businessDate && task.dueDate < businessDate && task.status !== 'DONE' ? 'task-overdue' : undefined}>Срок: {task.dueDate.split('-').reverse().join('.')}{businessDate && task.dueDate < businessDate && task.status !== 'DONE' && ' · Просрочена'}</p>
                )}

                {task.projectId !== null && (
                  <p>
                    Проект:{' '}
                    {projects.find(
                      (project) => project.id === task.projectId
                    )?.name ?? `#${task.projectId}`}
                  </p>
                )}

                {task.tags?.length > 0 && (
                  <p>
                    Теги:{' '}
                    {task.tags
                      .map((tag) => tag.name)
                      .join(', ')}
                  </p>
                )}

                <button
                  type="button"
                  onClick={() => handleEdit(task)}
                >
                  Изменить
                </button>

                <button
                  type="button"
                  onClick={() => handleDelete(task.id)}
                >
                  Удалить
                </button>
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
      </section>
    </main>
  )
}
