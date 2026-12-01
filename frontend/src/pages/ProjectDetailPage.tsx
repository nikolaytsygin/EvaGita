import LinkifiedText from '../components/LinkifiedText'
import { useRef, useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router-dom'
import { getProjectById, updateProject } from '../api/projects'
import { getTasks } from '../api/tasks'
import { useObjectDetails } from '../hooks/useObjectDetails'

import type { Project } from '../types/project'

const getProjectTasks = (projectId: number) => getTasks({ projectId })

export default function ProjectDetailPage() {
  const { id } = useParams()
  const { data, unavailable } = useObjectDetails(id, getProjectById)
  const [updated, setUpdated] = useState<Project>()
  const project = updated?.id === data?.id ? updated ?? data : data
  const { data: tasks, unavailable: tasksUnavailable } = useObjectDetails(
    project ? String(project.id) : undefined, getProjectTasks,
  )
  return (
    <main className="workspace-page">
      <Link to="/projects">К списку проектов</Link>
      {unavailable ? <p role="alert">Проект недоступен.</p> : !project ? <p role="status">Загрузка проекта…</p> : (
        <>
          <header><h1>{project.name}</h1><p>{project.description || 'Без описания'}</p></header>
          <ProjectEditor key={project.id} project={project} onSave={setUpdated} />
          <section aria-labelledby="project-tasks">
            <h2 id="project-tasks">Задачи проекта{tasks ? ` (${tasks.length})` : ''}</h2>
            {tasksUnavailable ? <p role="alert">Не удалось загрузить задачи проекта.</p> :
              !tasks ? <p role="status">Загрузка задач…</p> :
              tasks.length === 0 ? <p>В проекте пока нет задач.</p> :
              <ul>{tasks.map((task) => <li key={task.id}><LinkifiedText text={task.title} textHref={`/tasks/${task.id}`} /></li>)}</ul>}
          </section>
        </>
      )}
    </main>
  )
}

function ProjectEditor({ project, onSave }: { project: Project; onSave: (project: Project) => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')

  function open() {
    setName(project.name)
    setDescription(project.description ?? '')
    setError('')
    dialog.current?.showModal()
  }

  function close() {
    if (saving) return
    const dirty = name !== project.name || description !== (project.description ?? '')
    if (!dirty || window.confirm('Закрыть форму и потерять изменения?')) dialog.current?.close()
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (saving || !name.trim()) return
    setSaving(true)
    setError('')
    try {
      const result = await updateProject(project.id, { name: name.trim(), description: description.trim() })
      onSave(result)
      dialog.current?.close()
    } catch {
      setError('Не удалось сохранить проект.')
    } finally {
      setSaving(false)
    }
  }

  return (
    <>
      <button type="button" onClick={open}>Изменить проект</button>
      <dialog ref={dialog} className="task-editor" aria-labelledby="project-editor-title"
        onCancel={(event) => { event.preventDefault(); close() }}>
        <h2 id="project-editor-title">Редактирование проекта</h2>
        <form onSubmit={save}>
          <fieldset disabled={saving}>
            <label>Название проекта<input required maxLength={255} value={name} onChange={(event) => setName(event.target.value)} /></label>
            <label>Описание проекта<textarea value={description} onChange={(event) => setDescription(event.target.value)} /></label>
          </fieldset>
          {error && <p role="alert" className="form-error">{error}</p>}
          <button type="submit" disabled={saving || !name.trim()}>Сохранить</button>
          <button type="button" disabled={saving} onClick={close}>Отмена</button>
        </form>
      </dialog>
    </>
  )
}
