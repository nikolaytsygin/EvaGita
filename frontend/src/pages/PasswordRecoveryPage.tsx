import { useLayoutEffect, useState, useCallback, type FormEvent } from 'react'
import { isAxiosError } from 'axios'
import { Link, useLocation } from 'react-router-dom'
import SmartCaptchaWidget from '../components/SmartCaptchaWidget'
import { emailDeliveryAvailable } from '../emailDelivery'
import { requestPasswordRecovery, resetPassword } from '../api/auth'

export default function PasswordRecoveryPage({ reset }: { reset: boolean }) {
  const { hash } = useLocation()
  const [token, setToken] = useState(() => reset ? hash.slice(1) : '')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [error, setError] = useState('')
  const [captchaRequired, setCaptchaRequired] = useState(false)
  const [captchaToken, setCaptchaToken] = useState<string>()
  const [captchaResetKey, setCaptchaResetKey] = useState(0)
  const onCaptchaToken = useCallback((token: string) => { setCaptchaToken(token); setError('') }, [])
  const onCaptchaError = useCallback((message: string) => { setCaptchaToken(undefined); setError(message) }, [])
  const [loading, setLoading] = useState(false)
  const [done, setDone] = useState(false)
  const validToken = /^[A-Za-z0-9_-]{43}$/.test(token)

  useLayoutEffect(() => {
    if (reset && window.location.hash) {
      window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
    }
  }, [reset])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    if (!reset && !emailDeliveryAvailable) return
    if (reset && (password !== confirmation || !password.trim() || new TextEncoder().encode(password).length > 72)) {
      setError('Введи совпадающие пароли длиной не более 72 байт.')
      return
    }
    if (!reset && captchaRequired && !captchaToken) {
      setError('Пройди проверку CAPTCHA перед отправкой письма.')
      return
    }
    setLoading(true)
    try {
      if (reset) await resetPassword(token, password, confirmation)
      else await requestPasswordRecovery(email, captchaToken)
      setToken('')
      setPassword('')
      setConfirmation('')
      setDone(true)
    } catch (failure) {
      const status = isAxiosError(failure) ? failure.response?.status : undefined
      const code = isAxiosError<{ code?: string }>(failure) ? failure.response?.data?.code : undefined
      if (!reset && (status === 428 || code === 'CAPTCHA_INVALID' || code === 'CAPTCHA_UNAVAILABLE')) {
        setCaptchaRequired(true)
        setError(code === 'CAPTCHA_UNAVAILABLE' ? 'Проверка временно недоступна. Попробуй позже.' : code === 'CAPTCHA_INVALID' ? 'CAPTCHA не пройдена. Повтори проверку.' : 'Для отправки письма пройди проверку CAPTCHA.')
      } else if (status === 429) setError('Слишком много попыток. Попробуй через минуту.')
      else if (reset && status === 400) {
        setToken('')
        setError('Ссылка недействительна или устарела. Запроси новую.')
      } else setError('Не удалось выполнить запрос. Попробуй ещё раз.')
    } finally {
      if (!reset && captchaToken) {
        setCaptchaToken(undefined)
        setCaptchaResetKey(value => value + 1)
      }
      setLoading(false)
    }
  }

  return (
    <main className="auth-page">
      <div className="auth-card">
        <h1>{reset ? 'Новый пароль' : 'Восстановление доступа'}</h1>
        {done ? (
          <p role="status">{reset ? 'Пароль изменён. Войди с новым паролем.' :
            'Если аккаунт с таким подтверждённым адресом существует, инструкции будут отправлены на электронную почту.'}</p>
        ) : reset && !validToken ? (
          <><p role="alert">{error || 'Ссылка недействительна или устарела.'}</p>
            <Link to="/forgot-password">Запросить новую ссылку</Link></>
        ) : (
          <form onSubmit={(event) => void submit(event)}>
            {reset ? <>
              <label>Новый пароль<input required type="password" autoComplete="new-password" value={password} onChange={(event) => setPassword(event.target.value)} /></label>
              <label>Повтори пароль<input required type="password" autoComplete="new-password" value={confirmation} onChange={(event) => setConfirmation(event.target.value)} /></label>
            </> : <label>Электронная почта<input required type="email" autoComplete="email" maxLength={255} value={email} onChange={(event) => setEmail(event.target.value)} /></label>}
            {!reset && <SmartCaptchaWidget visible={captchaRequired} resetKey={captchaResetKey} onToken={onCaptchaToken} onError={onCaptchaError} />}
            {error && <p role="alert" className="form-error">{error}</p>}
            {!reset && !emailDeliveryAvailable && <p className="form-error" role="status">Отправка писем пока недоступна. Восстановление доступа по почте временно отключено.</p>}
            <button disabled={loading || (!reset && !emailDeliveryAvailable)} type="submit">{loading ? 'Подожди…' : reset ? 'Изменить пароль' : 'Отправить ссылку'}</button>
          </form>
        )}
        <p><Link to="/login" state={reset && done ? { accountNotice: 'Пароль изменён. Войди с новым паролем.' } : undefined}>Вернуться ко входу</Link></p>
      </div>
    </main>
  )
}
