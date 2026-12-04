import client from './client'
import type { TaskStatus, TaskPriority } from '../types/task'
export interface TaskInvitation { id: string; taskId: number; taskTitle: string; ownerName: string; email: string; state: string; expiresAt: string }
export interface SharedTask { id: number; title: string; description: string | null; descriptionDocument?: string | null; status: TaskStatus; priority: TaskPriority; dueDate: string | null; videoConferenceUrl: string | null; fileUrl: string | null; locationUrl?: string | null; taskVersion: number; ownerName: string }
export const getInvitations = async () => (await client.get<TaskInvitation[]>('/task-sharing/invitations')).data
export const getSharedTasks = async () => (await client.get<SharedTask[]>('/task-sharing/tasks')).data
export const getParticipants = async (id: number) => (await client.get<TaskInvitation[]>(`/task-sharing/tasks/${id}/participants`)).data
export const inviteParticipant = async (id: number, email: string) => { await client.post(`/task-sharing/tasks/${id}/invitations`, { email }) }
export const respondToInvitation = async (id: string, accept: boolean) => { await client.post(`/task-sharing/invitations/${id}/${accept ? 'accept' : 'decline'}`) }
export const revokeParticipant = async (taskId: number, id: string, notify = false) => { await client.delete(`/task-sharing/tasks/${taskId}/participants/${id}`, { params: { notify } }) }
export const changeSharedStatus = async (task: SharedTask, status: TaskStatus) => { await client.patch(`/task-sharing/tasks/${task.id}/status`, { status, taskVersion: task.taskVersion }) }
