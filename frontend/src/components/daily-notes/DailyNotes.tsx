import { isAxiosError } from 'axios'
import { useEffect, useState } from 'react'
import { getDailyNotes, saveDailyNotes, type DailyNotes as Notes } from '../../api/dailyNotes'

const LIMIT = 4000

export default function DailyNotes() {
  const [notes, setNotes] = useState<Notes | null>(null)
  const [savedNotes, setSavedNotes] = useState<Pick<Notes, 'todayNote' | 'tomorrowNote'> | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [conflict, setConflict] = useState(false)

  useEffect(() => {
    void getDailyNotes().then((value) => {
      setNotes(value)
      setSavedNotes(value)
    }).catch(() => setError('Не удалось загрузить заметки.'))
  }, [])

  const dirty = notes !== null && savedNotes !== null && (notes.todayNote !== savedNotes.todayNote || notes.tomorrowNote !== savedNotes.tomorrowNote)

  useEffect(() => {
    const beforeUnload = (event: BeforeUnloadEvent) => {
      if (dirty) event.preventDefault()
    }
    window.addEventListener('beforeunload', beforeUnload)
    return () => window.removeEventListener('beforeunload', beforeUnload)
  }, [dirty])

  if (!notes) return <section className="dashboard-panel">{error || 'Загружаем заметки…'}</section>

  const save = async () => {
    setBusy(true)
    setError('')
    try {
      const saved = await saveDailyNotes(notes)
      setNotes(saved)
      setSavedNotes(saved)
      setConflict(false)
    } catch (requestError) {
      if (isAxiosError(requestError) && requestError.response?.status === 409) {
        setConflict(true)
        setError('Заметки изменились в другой вкладке. Ваш текст сохранён в форме.')
      } else {
        setError('Не удалось сохранить заметки. Ваш текст сохранён в форме.')
      }
    } finally {
      setBusy(false)
    }
  }

  const reloadCurrent = async () => {
    if (!window.confirm('Заменить введённый текст актуальной версией с сервера?')) return
    setBusy(true)
    try {
      const current = await getDailyNotes()
      setNotes(current)
      setSavedNotes(current)
      setConflict(false)
      setError('Актуальная версия загружена.')
    } catch {
      setError('Не удалось загрузить актуальную версию.')
    } finally {
      setBusy(false)
    }
  }

  return <section className="dashboard-panel daily-notes-panel" aria-labelledby="daily-notes-title">
    <h2 className="visually-hidden" id="daily-notes-title">Ежедневные заметки</h2>
    <div className="daily-notes-fields">
      <label htmlFor="today-note">Я сегодня<textarea id="today-note" disabled={busy} maxLength={LIMIT} value={notes.todayNote} onChange={e => setNotes({ ...notes, todayNote: e.target.value })} /><small>{notes.todayNote.length}/{LIMIT}</small></label>
      <label htmlFor="tomorrow-note">Я завтра<textarea id="tomorrow-note" disabled={busy} maxLength={LIMIT} value={notes.tomorrowNote} onChange={e => setNotes({ ...notes, tomorrowNote: e.target.value })} /><small>{notes.tomorrowNote.length}/{LIMIT}</small></label>
    </div>
    <div className="daily-notes-actions"><button type="button" disabled={busy || !dirty} onClick={() => void save()}>{busy ? 'Сохраняем…' : 'Сохранить'}</button><span className={!busy && !dirty ? 'is-saved' : undefined} role="status">{busy ? 'Сохранение…' : dirty ? 'Есть несохранённые изменения' : 'Сохранено'}</span>{conflict && <button type="button" disabled={busy} onClick={() => void reloadCurrent()}>Загрузить актуальную версию</button>}</div>
    {error && <p className="form-error" role="alert">{error}</p>}
  </section>
}
