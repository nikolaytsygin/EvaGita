import UiIcon from './UiIcon'
import { useModalPageLock } from '../hooks/useModalPageLock'
import { useCallback, useEffect, useRef, useState, useId } from 'react'
import type { FormEvent } from 'react'
import { emailDeliveryAvailable } from '../emailDelivery'
import { getParticipants, inviteParticipant, revokeParticipant } from '../api/taskSharing'
import type { TaskInvitation } from '../api/taskSharing'
const states: Record<string, string> = { PENDING: 'Ожидает принятия', ACCEPTED: 'Участник' }
export default function TaskParticipants({ taskId }: { taskId: number }) {
  const [items, setItems] = useState<TaskInvitation[]>([])
  const [email, setEmail] = useState('')
  const [expandedTask, setExpandedTask] = useState<number | null>(null)
  const listId = useId()
  const rosterHeading = useRef<HTMLHeadingElement>(null)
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
    finally { flight.current = false; setBusy(false); restoreFocus() }
  }
  const restoreFocus = () => requestAnimationFrame(() => { if (trigger.current?.isConnected) trigger.current.focus(); else rosterHeading.current?.focus() })
  const active = items.filter(item => ['PENDING', 'ACCEPTED'].includes(item.state))
  const expanded = expandedTask === taskId
  const visible = expanded ? active : active.slice(0, 6)
  return <section className="task-sharing-panel collaborative-sharing compact-sharing" aria-label="Участники задачи">
    <div className="compact-sharing-main">
      <div className="compact-roster">
        <header className="compact-roster-heading"><h2 ref={rosterHeading} tabIndex={-1}>Участники <small>{loading ? '…' : active.length}</small></h2><span className="compact-owner">Вы — владелец</span></header>
        {loading ? <p role="status">Загрузка участников…</p> : active.length ? <><ul id={listId} className="compact-roster-list">{visible.map(item => <li key={item.id}><span className="participant-avatar" aria-hidden="true">{item.email.slice(0,2).toUpperCase()}</span><strong>{item.email}</strong><span className={`participant-state participant-state--${item.state.toLowerCase()}`}>{states[item.state]}</span><button type="button" className="participant-remove" aria-label={`Исключить ${item.email}`} disabled={busy} onClick={event => { trigger.current = event.currentTarget; setRemoving(item); setNotify(true) }}>×</button></li>)}</ul>{active.length > 6 && <div className="compact-roster-toggle"><span>Показаны {visible.length} из {active.length}</span><button type="button" aria-expanded={expanded} aria-controls={listId} onClick={() => setExpandedTask(expanded ? null : taskId)}>{expanded ? 'Свернуть' : 'Показать всех'}</button></div>}</> : <p className="compact-roster-empty">Других участников пока нет.</p>}
      </div>
      <form onSubmit={invite} className="collaborative-invite compact-invite"><h3>Пригласить участника</h3><div className="compact-invite-controls"><label><span className="visually-hidden">Email пользователя EvaGita</span><input type="email" required maxLength={254} value={email} onChange={event => setEmail(event.target.value)} disabled={busy} placeholder="Email пользователя EvaGita" /></label><button type="submit" className="primary-action" aria-label="Отправить приглашение" disabled={busy || loading}>{busy ? 'Отправляем…' : 'Пригласить'}</button></div><small>До 20 приглашений на задачу</small></form>
    </div>
    <p className="participant-rights compact-sharing-rights"><UiIcon name="info" /><span>Участник видит только эту задачу и может менять её статус.</span></p>
    {message && <p role="status" className="compact-sharing-feedback">{message}</p>}{error && <div role="alert" className="compact-sharing-feedback"><p>{error}</p><button type="button" disabled={busy || loading} onClick={() => void load()}>Повторить загрузку</button></div>}
    <dialog ref={dialog} className="participant-confirm" aria-labelledby="participant-confirm-title" onCancel={event => { if (busy) event.preventDefault() }} onClose={() => { setRemoving(null); restoreFocus() }}>
      <h2 id="participant-confirm-title">Исключить участника?</h2><p>Пользователь потеряет доступ к этой задаче и больше не сможет менять её статус.</p><strong className="participant-address">{removing?.email}</strong>
      <label className="participant-notify"><input type="checkbox" checked={notify} disabled={busy} onChange={event => setNotify(event.target.checked)} />Отправить письмо участнику</label><p className="participant-mail-note">{notify ? 'После исключения уведомление об отзыве доступа будет поставлено в очередь отправки.' : 'Почтовое уведомление не будет отправлено.'}</p>
      <div className="participant-confirm-actions"><button type="button" disabled={busy} onClick={() => dialog.current?.close()}>Отмена</button><button type="button" className="participant-danger" disabled={busy} onClick={() => void revoke()}>{busy ? 'Исключаем…' : 'Исключить участника'}</button></div>
    </dialog>
  </section>
}
