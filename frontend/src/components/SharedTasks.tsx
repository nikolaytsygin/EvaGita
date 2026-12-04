import TaskSelect from './TaskSelect'
import { useCallback, useEffect, useState } from 'react'
import { isAxiosError } from 'axios'
import { changeSharedStatus, getInvitations, getSharedTasks, respondToInvitation } from '../api/taskSharing'
import type { SharedTask, TaskInvitation } from '../api/taskSharing'
import type { TaskStatus } from '../types/task'
import LinkifiedText from './LinkifiedText'
import DescriptionView from './description/DescriptionView'
import UiIcon from './UiIcon'
import { httpHref } from '../utils/httpLink'
const statuses: Record<TaskStatus, string> = { TODO: 'К выполнению', IN_PROGRESS: 'В работе', DONE: 'Выполнено' }
const priorities = { LOW: 'Низкий', MEDIUM: 'Средний', HIGH: 'Высокий' }
export default function SharedTasks() {
  const [invitations, setInvitations] = useState<TaskInvitation[]>([])
  const [tasks, setTasks] = useState<SharedTask[]>([])
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const load = useCallback(async () => {
    try { const [pending, shared] = await Promise.all([getInvitations(), getSharedTasks()]); setInvitations(pending); setTasks(shared) }
    finally { setLoading(false) }
  }, [])
  useEffect(() => { let active = true; void load().catch(() => { if (active) setError('Не удалось загрузить приглашения и общие задачи.') }); return () => { active = false } }, [load])
  async function act(action: () => Promise<void>) {
    setBusy(true); setError('')
    try {
      await action()
      try { await load() }
      catch { setError('Действие выполнено, но список не удалось обновить. Повтори загрузку общих задач.') }
    }
    catch (failure) { setError(isAxiosError(failure) && failure.response?.status === 409 ? 'Задача или приглашение изменились. Обнови список перед повторной попыткой.' : 'Действие не выполнено. Приглашение могло истечь или доступ был отозван.') }
    finally { setBusy(false) }
  }
  async function refresh() {
    setBusy(true); setError('')
    try { await load() }
    catch { setError('Не удалось обновить список.') }
    finally { setBusy(false) }
  }
  return <section className="task-sharing-panel" aria-label="Со мной поделились">
    <details><summary>Со мной поделились{invitations.length ? ` · Приглашений: ${invitations.length}` : ''}</summary><div className="sharing-content">
    <p>Приглашения для подтверждённого аккаунта и задачи, которыми поделились с тобой.</p>
    {loading && <p role="status">Загрузка приглашений…</p>}
    {error && <p role="alert">{error}</p>}
    <button type="button" disabled={busy || loading} onClick={() => void refresh()}>Обновить общие задачи</button>
    {!loading && invitations.length === 0 && tasks.length === 0 && !error && <p>Новых приглашений и общих задач пока нет.</p>}
    {invitations.map(invite => <article key={invite.id}><h3><LinkifiedText text={invite.taskTitle} /></h3><p>Приглашает {invite.ownerName}. Можно просматривать задачу и менять статус. Принять до {new Date(invite.expiresAt).toLocaleDateString('ru-RU', { timeZone: 'UTC' })} (UTC).</p><button type="button" disabled={busy} onClick={() => void act(() => respondToInvitation(invite.id, true))}>Принять приглашение</button><button type="button" disabled={busy} onClick={() => void act(() => respondToInvitation(invite.id, false))}>Отклонить</button></article>)}
    {tasks.map(task => <article key={task.id} className={task.status === 'DONE' ? 'shared-task-completed' : ''}><h3><LinkifiedText text={task.title} /></h3><p>Владелец: {task.ownerName}</p><div className="task-description-text"><DescriptionView text={task.description || 'Без описания'} document={task.descriptionDocument} /></div><p>Приоритет: {priorities[task.priority]} · Срок: {task.dueDate ? task.dueDate.split('-').reverse().join('.') : 'Без срока'}</p><label>Статус задачи «{task.title}»<TaskSelect label={`Статус задачи «${task.title}»`} value={task.status} disabled={busy || loading} onChange={value => void act(() => changeSharedStatus(task,value as TaskStatus))} options={Object.entries(statuses).map(([value,label]) => ({value,label}))} /></label>{task.videoConferenceUrl && httpHref(task.videoConferenceUrl) && <p><a href={httpHref(task.videoConferenceUrl)!} target="_blank" rel="noopener noreferrer"><UiIcon name="video" />Видеоконференция</a></p>}{task.fileUrl && httpHref(task.fileUrl) && <p><a href={httpHref(task.fileUrl)!} target="_blank" rel="noopener noreferrer"><UiIcon name="material" />Материал</a></p>}{task.locationUrl && httpHref(task.locationUrl) && <p><a href={httpHref(task.locationUrl)!} target="_blank" rel="noopener noreferrer"><UiIcon name="place" />Место</a></p>}</article>)}
    </div></details>
  </section>
}
