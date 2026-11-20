import client from './client'
import type { Task } from '../types/task'
export interface CalendarResponse { businessDate: string; from: string; to: string; tasks: Pick<Task, 'id'|'title'|'status'|'priority'|'dueDate'>[] }
export const getCalendar = async (from: string, to: string) => (await client.get<CalendarResponse>('/calendar', { params: { from, to } })).data
