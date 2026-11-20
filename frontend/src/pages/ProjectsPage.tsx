import { Link } from 'react-router-dom'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import {
  createProject,
  deleteProject,
  getProjects,
  updateProject,
} from '../api/projects'
import type { Project } from '../types/project'

const emptyForm = {
  name: '',
  description: '',
}

function ProjectsPage() {
  const createDialog = useRef<HTMLDialogElement>(null)
  const closeCreate = () => {
    if (!saving && ((!name && !description) || window.confirm('Закрыть форму и потерять изменения?'))) createDialog.current?.close()
  }
  const [projects, setProjects] = useState<Project[]>([])
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [editingId, setEditingId] = useState<number | null>(null)
  const [editingName, setEditingName] = useState('')
  const [editingDescription, setEditingDescription] = useState('')
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')

  const loadProjects = async () => {
    try {
      setError('')
      const data = await getProjects()
      setProjects(data)
    } catch {
      setError('Не удалось загрузить проекты.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    const load = async () => {
      await loadProjects()
    }

    void load()
  }, [])

  const handleCreate = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()

    if (!name.trim()) {
      setError('Укажи название проекта.')
      return
    }

    try {
      setSaving(true)
      setError('')

      const project = await createProject({
        name: name.trim(),
        description: description.trim() || undefined,
      })

      setProjects((current) => [...current, project])
      setName(emptyForm.name)
      setDescription(emptyForm.description)
      createDialog.current?.close()
    } catch {
      setError('Не удалось создать проект.')
    } finally {
      setSaving(false)
    }
  }

  const startEditing = (project: Project) => {
    setEditingId(project.id)
    setEditingName(project.name)
    setEditingDescription(project.description ?? '')
    setError('')
  }

  const cancelEditing = () => {
    setEditingId(null)
    setEditingName('')
    setEditingDescription('')
  }

  const handleUpdate = async (id: number) => {
    if (!editingName.trim()) {
      setError('Укажи название проекта.')
      return
    }

    try {
      setSaving(true)
      setError('')

      const updated = await updateProject(id, {
        name: editingName.trim(),
        description: editingDescription.trim() || undefined,
      })

      setProjects((current) =>
        current.map((project) => (project.id === id ? updated : project)),
      )

      cancelEditing()
    } catch {
      setError('Не удалось сохранить проект.')
    } finally {
      setSaving(false)
    }
  }

  const handleDelete = async (id: number) => {
    if (!window.confirm('Удалить этот проект?')) {
      return
    }

    try {
      setError('')
      await deleteProject(id)
      setProjects((current) => current.filter((project) => project.id !== id))
    } catch {
      setError('Не удалось удалить проект.')
    }
  }

  return (
    <main className="tasks-page workspace-page">
      <section className="page-hero">
        <div>
          <h1>Проекты</h1>
          <p>Самостоятельные рабочие пространства для ваших задач.</p>
        </div>
        <button type="button" className="primary-action" onClick={() => createDialog.current?.showModal()}>+ Новый проект</button>
      </section>

      {error && <div className="error-message">{error}</div>}

      <dialog ref={createDialog} className="task-editor" aria-labelledby="create-project-title" onCancel={(event) => { event.preventDefault(); closeCreate() }}>
        <h2 id="create-project-title">Новый проект</h2>

        <form className="task-form" onSubmit={handleCreate}>
          <label>
            Название
            <input
              type="text"
              value={name}
              onChange={(event) => setName(event.target.value)}
              placeholder="Название проекта"
            />
          </label>

          <label>
            Описание
            <textarea
              value={description}
              onChange={(event) => setDescription(event.target.value)}
              placeholder="Описание проекта"
              rows={3}
            />
          </label>

          <button type="submit" disabled={saving}>
            {saving ? 'Создаём…' : 'Создать проект'}
          </button>
          <button type="button" disabled={saving} onClick={closeCreate}>Отмена</button>
        </form>
      </dialog>

      <section className="tasks-list workspace-list">
        <div className="section-heading">
          <h2>Ваши проекты</h2>
          <span>{projects.length}</span>
        </div>

        {loading ? (
          <p className="empty-state">Загрузка проектов…</p>
        ) : projects.length === 0 ? (
          <p className="empty-state">Проектов пока нет.</p>
        ) : (
          <div className="project-list entity-grid">
            {projects.map((project) => (
              <article className="task-card entity-card" key={project.id}>
                {editingId === project.id ? (
                  <div className="task-edit-form">
                    <label>
                      Название
                      <input
                        type="text"
                        value={editingName}
                        onChange={(event) =>
                          setEditingName(event.target.value)
                        }
                      />
                    </label>

                    <label>
                      Описание
                      <textarea
                        value={editingDescription}
                        onChange={(event) =>
                          setEditingDescription(event.target.value)
                        }
                        rows={3}
                      />
                    </label>

                    <div className="task-actions">
                      <Link className="button-link" to={`/projects/${project.id}`}>Открыть</Link>
                      <button
                        type="button"
                        onClick={() => void handleUpdate(project.id)}
                        disabled={saving}
                      >
                        Сохранить
                      </button>

                      <button
                        type="button"
                        className="secondary-button"
                        onClick={cancelEditing}
                        disabled={saving}
                      >
                        Отмена
                      </button>
                    </div>
                  </div>
                ) : (
                  <>
                    <div className="task-card-header">
                      <div>
                        <h3><Link to={`/projects/${project.id}`}>{project.name}</Link></h3>

                      </div>
                    </div>

                    {project.description && (
                      <p className="task-description">{project.description}</p>
                    )}

                    <div className="task-actions">
                      <Link className="button-link" to={`/projects/${project.id}`}>Открыть</Link>
                      <button
                        type="button"
                        onClick={() => startEditing(project)}
                      >
                        Изменить
                      </button>

                      <button
                        type="button"
                        className="danger-button"
                        onClick={() => void handleDelete(project.id)}
                      >
                        Удалить
                      </button>
                    </div>
                  </>
                )}
              </article>
            ))}
          </div>
        )}
      </section>
    </main>
  )
}

export default ProjectsPage
