import { emailDeliveryAvailable } from '../emailDelivery'
import { useCallback, useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { getParticipants, inviteParticipant, revokeParticipant } from '../api/taskSharing'
import type { TaskInvitation } from '../api/taskSharing'
const states: Record<string, string> = { PENDING: 'Ожидает принятия', ACCEPTED: 'Участник', DECLINED: 'Отклонено', REVOKED: 'Доступ отозван', EXPIRED: 'Срок истёк' }
export default function TaskParticipants({ taskId }: { taskId: number }) {
  const [items, setItems] = useState<TaskInvitation[]>([])
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const load = useCallback(async () => {
    try { setItems(await getParticipants(taskId)); setError('') }
    catch { setError('Не удалось загрузить участников. Повтори попытку.') }
    finally { setLoading(false) }
  }, [taskId])
  useEffect(() => {
    let active = true
    void getParticipants(taskId).then(items => { if (active) { setItems(items); setError('') } })
      .catch(() => { if (active) setError('Не удалось загрузить участников. Повтори попытку.') })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [taskId])
  async function invite(event: FormEvent) {
    event.preventDefault(); setBusy(true); setError(''); setMessage('')
    try {
      await inviteParticipant(taskId, email.trim()); setEmail(''); await load()
      setMessage(emailDeliveryAvailable
        ? 'Запрос сохранён. Для подтверждённого аккаунта приглашение доступно в EvaGita, а почтовое уведомление поставлено в очередь. Доставка может занять время.'
        : 'Запрос сохранён. Приглашение доступно внутри EvaGita, если адрес принадлежит подтверждённому аккаунту. Почтовая отправка пока не подключена.')
    } catch { setError('Не удалось пригласить участника. Проверь адрес; нельзя приглашать себя. Максимум — 20 адресов.') }
    finally { setBusy(false) }
  }
  async function revoke(id: string) {
    if (!window.confirm('Отозвать приглашение или доступ к этой задаче?')) return
    setBusy(true); setError(''); setMessage('')
    try { await revokeParticipant(taskId, id); await load(); setMessage('Доступ отозван.') }
    catch { setError('Не удалось отозвать доступ. Повтори попытку.') }
    finally { setBusy(false) }
  }
  return <section className="task-sharing-panel" aria-label="Участники задачи">
    <details><summary>Участники задачи</summary><div className="sharing-content">
    <p>После принятия участник увидит задачу и сможет менять её статус. Проект и другие задачи останутся закрытыми.</p>
    <form onSubmit={invite} className="task-invite-form"><label>Email пользователя EvaGita<input type="email" required maxLength={254} value={email} onChange={event => setEmail(event.target.value)} disabled={busy} /></label><button type="submit" disabled={busy || loading}>Пригласить</button></form>
    {loading ? <p role="status">Загрузка участников…</p> : items.length ? <ul>{items.map(item => <li key={item.id}><span>{item.email} — {states[item.state] || item.state}</span>{['PENDING', 'ACCEPTED'].includes(item.state) && <button type="button" disabled={busy} onClick={() => void revoke(item.id)}>Отозвать доступ<span className="visually-hidden">: {item.email}</span></button>}</li>)}</ul> : <p>Участников пока нет.</p>}
    {message && <p role="status">{message}</p>}
    {error && <div role="alert"><p>{error}</p><button type="button" disabled={busy || loading} onClick={() => void load()}>Повторить загрузку</button></div>}
    </div></details>
  </section>
}
