import client from './client'
export interface DailyNotes { todayNote:string; tomorrowNote:string; businessDate:string; updatedAt:string; version:number }
export const getDailyNotes=async()=> (await client.get<DailyNotes>('/daily-notes')).data
export const saveDailyNotes = async ({ todayNote, tomorrowNote, version }: Pick<DailyNotes, 'todayNote' | 'tomorrowNote' | 'version'>) =>
  (await client.put<DailyNotes>('/daily-notes', { todayNote, tomorrowNote, expectedVersion: version })).data
