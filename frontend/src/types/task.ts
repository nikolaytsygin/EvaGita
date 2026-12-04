export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'DONE'

export type TaskPriority = 'LOW' | 'MEDIUM' | 'HIGH'

export interface Task {
  id: number
  title: string
  videoConferenceUrl?: string | null
  locationUrl?: string | null
  fileUrl?: string | null
  descriptionDocument?: string | null
  description: string | null
  status: TaskStatus
  priority: TaskPriority
  dueDate: string | null
  projectId: number | null
  createdAt: string
  updatedAt: string
  taskVersion: number
}

export interface TaskRequest {
  participantEmails?: string[]
  title: string
  videoConferenceUrl?: string | null
  locationUrl?: string | null
  fileUrl?: string | null
  descriptionDocument?: string | null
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
  dueDateFrom?: string
  dueDateTo?: string
}

export interface TaskStatusStatistics {
  todo: number
  inProgress: number
  done: number
}
