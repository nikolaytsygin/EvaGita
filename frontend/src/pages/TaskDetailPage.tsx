import { Link, useParams } from 'react-router-dom'
import { getTaskById } from '../api/tasks'
import { useObjectDetails } from '../hooks/useObjectDetails'

import { TaskWorkspace } from './TasksPage'

export default function TaskDetailPage() {
  const { id } = useParams()
  const { data: task, unavailable } = useObjectDetails(id, getTaskById)
  if (task) return <TaskWorkspace key={task.id} dashboard={false} detailTask={task} />
  return <main className="workspace-page"><Link to="/tasks">К списку задач</Link>
    <p role={unavailable ? 'alert' : 'status'}>{unavailable ? 'Задача недоступна.' : 'Загрузка задачи…'}</p>
  </main>
}
