export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'DONE'

export type TaskPriority = 'LOW' | 'MEDIUM' | 'HIGH'

export interface Tag {
  id: number
  name: string
  color?: string | null
  description?: string | null
}

export interface Task {
  id: number
  title: string
  videoConferenceUrl?: string | null
  fileUrl?: string | null
  description: string | null
  status: TaskStatus
  priority: TaskPriority
  dueDate: string | null
  projectId: number | null
  tags: Tag[]
  createdAt: string
  updatedAt: string
  taskVersion: number
}

export interface TaskRequest {
  participantEmails?: string[]
  title: string
  videoConferenceUrl?: string | null
  fileUrl?: string | null
  description: string
  status: TaskStatus
  priority: TaskPriority
  dueDate: string | null
  projectId: number | null
  taskVersion?: number
}

export interface TaskFilters {
  status?: TaskStatus
  priority?: TaskPriority
  projectId?: number
  tagId?: number
  dueDateFrom?: string
  dueDateTo?: string
}

export interface TaskStatusStatistics {
  todo: number
  inProgress: number
  done: number
}
