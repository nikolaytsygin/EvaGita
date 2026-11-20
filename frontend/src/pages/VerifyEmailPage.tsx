import { useState } from 'react'
import { confirmEmail } from '../api/auth'

export default function VerifyEmailPage() {
  const [token, setToken] = useState(() => window.location.hash.slice(1))
  const [status, setStatus] = useState<'ready' | 'loading' | 'success' | 'error'>(
    () => window.location.hash ? 'ready' : 'error',
  )

  const verify = async () => {
    window.history.replaceState(window.history.state, '', window.location.pathname)
    setStatus('loading')
    try {
      await confirmEmail(token)
      setToken('')
      setStatus('success')
    } catch {
      setStatus('error')
    }
  }

  return (
    <main className="auth-page">
      <div className="auth-card">
        <h1>Подтверждение электронной почты</h1>
        {status === 'ready' || status === 'loading' ? (
          <button type="button" disabled={status === 'loading'} onClick={() => void verify()}>
            {status === 'loading' ? 'Проверяем…' : 'Подтвердить адрес'}
          </button>
        ) : null}
        {status === 'success' && (
          <p role="status">Адрес подтверждён. Если это новый основной адрес, войди с ним снова.</p>
        )}
        {status === 'error' && (
          <p role="alert">Не удалось подтвердить адрес. Войди в профиль и запроси новую ссылку.</p>
        )}
        <a href="/profile">Перейти в профиль</a>
      </div>
    </main>
  )
}
