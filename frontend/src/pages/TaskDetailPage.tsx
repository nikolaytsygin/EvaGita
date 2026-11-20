import { Link, useParams } from 'react-router-dom'
import { getTaskById } from '../api/tasks'
import { useObjectDetails } from '../hooks/useObjectDetails'

const statusLabels = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorityLabels = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }

export default function TaskDetailPage() {
  const { id } = useParams()
  const { data: task, unavailable } = useObjectDetails(id, getTaskById)
  return (
    <main className="workspace-page">
      <Link to="/tasks">К списку задач</Link>
      {unavailable ? <p role="alert">Задача недоступна.</p> : !task ? <p role="status">Загрузка задачи…</p> : (
        <article>
          <h1>{task.title}</h1>
          <p>{task.description || 'Без описания'}</p>
          <dl>
            <dt>Статус</dt><dd>{statusLabels[task.status]}</dd>
            <dt>Приоритет</dt><dd>{priorityLabels[task.priority]}</dd>
            <dt>Срок</dt><dd>{task.dueDate ? task.dueDate.split('-').reverse().join('.') : 'Без срока'}</dd>
            <dt>Проект</dt><dd>{task.projectId === null ? 'Без проекта' : <Link to={`/projects/${task.projectId}`}>Открыть проект</Link>}</dd>
            <dt>Теги</dt><dd>{task.tags.map((tag) => tag.name).join(', ') || 'Без тегов'}</dd>
          </dl>
          <Link to={`/tasks?edit=${task.id}`}>Изменить задачу</Link>
        </article>
      )}
    </main>
  )
}
