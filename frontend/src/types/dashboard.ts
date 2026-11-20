export interface Dashboard {
  totalTasks: number
  todoTasks: number
  inProgressTasks: number
  doneTasks: number
  lowPriorityTasks: number
  mediumPriorityTasks: number
  highPriorityTasks: number
  overdueTasks: number
  businessDate: string
  taskPreview: Array<{
    id: number
    title: string
    status: 'TODO' | 'IN_PROGRESS' | 'DONE'
    priority: 'LOW' | 'MEDIUM' | 'HIGH'
    dueDate: string | null
  }>
}
