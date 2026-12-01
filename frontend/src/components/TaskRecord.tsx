import LinkifiedText from './LinkifiedText'
import { httpHref } from '../utils/httpLink'
import { Link } from 'react-router-dom'
import type { Task } from '../types/task'
const statuses = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorities = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }
export default function TaskRecord({ task, projectName, onEdit }: { task: Task; projectName?: string; onEdit: () => void }) {
  return <article className="task-record">
    <nav className="breadcrumbs" aria-label="Путь к задаче"><Link to="/tasks">Задачи</Link><span>/</span><span><LinkifiedText text={task.title} /></span></nav>
    <header className="task-record-heading"><div><h1><LinkifiedText text={task.title} /></h1><p className="task-description-text"><LinkifiedText text={task.description || 'Без описания'} /></p></div><button type="button" className="primary-action" onClick={onEdit}>✎ Изменить задачу</button></header>
    <dl>
      <dt>Статус</dt><dd><span className={`status-badge status-badge--${task.status.toLowerCase()}`}>{statuses[task.status]}</span></dd>
      <dt>Приоритет</dt><dd><span className={`priority-label priority-label--${task.priority.toLowerCase()}`}><i aria-hidden="true" />{priorities[task.priority]}</span></dd>
      <dt>Срок</dt><dd>{task.dueDate ? task.dueDate.split('-').reverse().join('.') : 'Без срока'}</dd>
      <dt>Проект</dt><dd>{task.projectId === null ? 'Без проекта' : <span><span className="project-pill"><LinkifiedText text={projectName || 'Проект'} /></span><Link to={`/projects/${task.projectId}`}>Открыть проект</Link></span>}</dd>
      <dt>Видеоконференция</dt><dd>{task.videoConferenceUrl && httpHref(task.videoConferenceUrl) ? <a href={httpHref(task.videoConferenceUrl)!} target="_blank" rel="noopener noreferrer">Подключиться к встрече</a> : 'Не указана'}</dd>
      <dt>Файл</dt><dd>{task.fileUrl && httpHref(task.fileUrl) ? <a href={httpHref(task.fileUrl)!} target="_blank" rel="noopener noreferrer">Открыть файл в хранилище</a> : 'Не указан'}</dd>
      <dt>Теги</dt><dd>{task.tags.length ? task.tags.map((tag) => <span key={tag.id} className="project-pill"><LinkifiedText text={tag.name} /></span>) : 'Без тегов'}</dd>
    </dl>
  </article>
}
