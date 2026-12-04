import { useModalPageLock } from '../hooks/useModalPageLock'
import { useCallback, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { emailDeliveryAvailable } from '../emailDelivery'
import { getParticipants, inviteParticipant, revokeParticipant } from '../api/taskSharing'
import type { TaskInvitation } from '../api/taskSharing'
const states: Record<string, string> = { PENDING: 'Ожидает принятия', ACCEPTED: 'Участник' }
export default function TaskParticipants({ taskId }: { taskId: number }) {
  const [items, setItems] = useState<TaskInvitation[]>([])
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const flight = useRef(false)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [removing, setRemoving] = useState<TaskInvitation | null>(null)
  useModalPageLock(removing !== null)
  const [notify, setNotify] = useState(true)
  const dialog = useRef<HTMLDialogElement>(null)
  const trigger = useRef<HTMLButtonElement | null>(null)
  useEffect(() => { if (removing && dialog.current && !dialog.current.open) dialog.current.showModal() }, [removing])
  const load = useCallback(async () => {
    try { setItems(await getParticipants(taskId)); setError('') }
    catch { setError('Не удалось загрузить участников. Повтори попытку.') }
    finally { setLoading(false) }
  }, [taskId])
  useEffect(() => {
    let active = true
    void getParticipants(taskId).then(rows => { if (active) { setItems(rows); setError('') } })
      .catch(() => { if (active) setError('Не удалось загрузить участников. Повтори попытку.') })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [taskId])
  async function invite(event: FormEvent) {
    event.preventDefault(); if (flight.current) return
    flight.current = true; setBusy(true); setError(''); setMessage('')
    try {
      await inviteParticipant(taskId, email.trim()); setEmail(''); await load()
      setMessage(emailDeliveryAvailable ? 'Запрос сохранён. Для подтверждённого аккаунта приглашение доступно в EvaGita, а письмо поставлено в очередь.' : 'Запрос сохранён. Приглашение доступно внутри EvaGita для подтверждённого аккаунта; почтовая отправка пока не подключена.')
    } catch { setError('Не удалось пригласить участника. Проверь адрес; нельзя приглашать себя. Максимум — 20 адресов.') }
    finally { flight.current = false; setBusy(false) }
  }
  async function revoke() {
    if (!removing || flight.current) return
    flight.current = true; setBusy(true); setError(''); setMessage('')
    try {
      await revokeParticipant(taskId, removing.id, notify)
      dialog.current?.close(); setRemoving(null); await load()
      setMessage(notify ? 'Доступ отозван. Для подходящего подтверждённого адреса уведомление поставлено в очередь; доставка может занять время.' : 'Доступ отозван без почтового уведомления.')
    } catch { setError('Не удалось отозвать доступ. Повтори попытку.'); dialog.current?.close() }
    finally { flight.current = false; setBusy(false); trigger.current?.focus() }
  }
  const active = items.filter(item => ['PENDING', 'ACCEPTED'].includes(item.state))
  return <section className="task-sharing-panel collaborative-sharing" aria-label="Участники задачи">
    <h2>Участники <small>{active.length}</small></h2><p className="detail-owner">Ты — владелец задачи</p>
    {loading ? <p role="status">Загрузка участников…</p> : active.length ? <ul>{active.map(item => <li key={item.id}><span className="participant-avatar" aria-hidden="true">{item.email.slice(0,2).toUpperCase()}</span><div><strong>{item.email}</strong><small>{states[item.state]}</small></div><button type="button" className="participant-remove" aria-label={`Исключить ${item.email}`} disabled={busy} onClick={event => { trigger.current = event.currentTarget; setRemoving(item); setNotify(true) }}>×</button></li>)}</ul> : <p>Других участников пока нет.</p>}
    <p className="participant-rights">После принятия участник увидит эту задачу и сможет менять её статус. Проект и другие задачи останутся закрытыми.</p>
    <form onSubmit={invite} className="collaborative-invite"><h3>Пригласить в задачу</h3><label>Email пользователя EvaGita<input type="email" required maxLength={254} value={email} onChange={event => setEmail(event.target.value)} disabled={busy} placeholder="name@example.com" /></label><button type="submit" className="primary-action" disabled={busy || loading}>Отправить приглашение</button></form>
    {message && <p role="status">{message}</p>}{error && <div role="alert"><p>{error}</p><button type="button" disabled={busy || loading} onClick={() => void load()}>Повторить загрузку</button></div>}
    <dialog ref={dialog} className="participant-confirm" aria-labelledby="participant-confirm-title" onCancel={event => { if (busy) event.preventDefault() }} onClose={() => { setRemoving(null); trigger.current?.focus() }}>
      <h2 id="participant-confirm-title">Исключить участника?</h2><p>Пользователь потеряет доступ к этой задаче и больше не сможет менять её статус.</p><strong className="participant-address">{removing?.email}</strong>
      <label className="participant-notify"><input type="checkbox" checked={notify} disabled={busy} onChange={event => setNotify(event.target.checked)} />Отправить письмо участнику</label><p className="participant-mail-note">{notify ? 'После исключения уведомление об отзыве доступа будет поставлено в очередь отправки.' : 'Почтовое уведомление не будет отправлено.'}</p>
      <div className="participant-confirm-actions"><button type="button" disabled={busy} onClick={() => dialog.current?.close()}>Отмена</button><button type="button" className="participant-danger" disabled={busy} onClick={() => void revoke()}>{busy ? 'Исключаем…' : 'Исключить участника'}</button></div>
    </dialog>
  </section>
}
