import { useState, type FormEvent } from 'react'
import axios from 'axios'
import { Link, useNavigate } from 'react-router-dom'
import { changePassword, requestEmailChange, requestEmailVerification, updateCurrentUser } from '../api/auth'
import { useAuth } from '../hooks/useAuth'
import { emailDeliveryAvailable } from '../emailDelivery'
import './profile.css'

function getApiError(error: unknown, fallback: string): string {
  if (axios.isAxiosError(error)) {
    if (error.response?.status === 429) {
      return 'Слишком много запросов. Попробуй через минуту.'
    }
    if (error.response?.status === 503) {
      return 'Почтовый сервис недоступен. Попробуй отправить письмо позже.'
    }
    if (error.response?.status === 409) {
      return 'Это имя пользователя или адрес электронной почты уже используются.'
    }
    if (error.response?.status === 400) {
      return 'Проверь введённые данные и попробуй ещё раз.'
    }
  }
  return fallback
}

export default function ProfilePage() {
  const { user, updateUser, logout } = useAuth()
  const navigate = useNavigate()

  const [username, setUsername] = useState(user?.username ?? '')
  const [email, setEmail] = useState(user?.email ?? '')
  const [profileLoading, setProfileLoading] = useState(false)
  const [profileError, setProfileError] = useState('')
  const [profileSuccess, setProfileSuccess] = useState('')

  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [passwordLoading, setPasswordLoading] = useState(false)
  const [passwordError, setPasswordError] = useState('')

  const redirectToLogin = async (accountNotice: string) => {
    navigate('/login', {
      replace: true,
      state: { accountNotice },
    })

    try {
      await logout()
    } catch {
      navigate('/login', {
        replace: true,
        state: {
          accountNotice,
          logoutError:
            'Серверное завершение сессии не подтверждено. При следующем входе сессия будет обновлена.',
        },
      })
    }
  }

  const sendVerification = async (pending: boolean) => {
    setProfileLoading(true)
    setProfileError('')
    setProfileSuccess('')
    try {
      await requestEmailVerification(pending)
      setProfileSuccess('Ссылка для подтверждения отправлена.')
    } catch (error) {
      setProfileError(getApiError(error, 'Не удалось отправить письмо.'))
    } finally {
      setProfileLoading(false)
    }
  }

  const handleProfileSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setProfileError('')
    setProfileSuccess('')

    const nextUsername = username.trim()
    const nextEmail = email.trim()

    if (!nextUsername || !nextEmail) {
      setProfileError('Заполни имя пользователя и электронную почту.')
      return
    }

    if (!user) return
    const identityChanged = nextUsername !== user.username
    const emailChanged = nextEmail.toLowerCase() !== user.email.toLowerCase()

    setProfileLoading(true)

    try {
      if (emailChanged) {
        await requestEmailChange(nextEmail)
        updateUser({ ...user, pendingEmail: nextEmail.toLowerCase() })
        setEmail(user.email)
      }

      const updatedUser = await updateCurrentUser({
        username: nextUsername,
        email: user.email,
      })

      if (identityChanged) {
        await redirectToLogin(
          'Данные аккаунта изменены. Войди снова с новыми учётными данными.',
        )
      } else {
        updateUser(updatedUser)
        setProfileSuccess(emailChanged ? 'Ссылка отправлена. Основной адрес пока прежний.' : 'Данные профиля сохранены.')
      }
    } catch (error) {
      setProfileError(
        getApiError(error, 'Не удалось сохранить данные профиля.'),
      )
    } finally {
      setProfileLoading(false)
    }
  }

  const handlePasswordSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setPasswordError('')

    if (newPassword !== confirmPassword) {
      setPasswordError('Новый пароль и подтверждение не совпадают.')
      return
    }

    setPasswordLoading(true)

    try {
      await changePassword({ currentPassword, newPassword })
      await redirectToLogin('Пароль изменён. Войди снова с новым паролем.')
    } catch (error) {
      if (axios.isAxiosError(error) && error.response?.status === 400) {
        setPasswordError('Текущий пароль указан неверно или новый пароль не прошёл проверку.')
      } else {
        setPasswordError(
          getApiError(error, 'Не удалось изменить пароль. Попробуй ещё раз.'),
        )
      }
    } finally {
      setPasswordLoading(false)
    }
  }

  return (
    <main className="profile-page">
      <div className="profile-shell">
        <header className="profile-heading">
          <div>
            <p className="profile-eyebrow">Настройки аккаунта</p>
            <h2>Мой профиль</h2>
            <p>Управляй личными данными и безопасностью своего аккаунта.</p>
          </div>
          <div className="profile-avatar" aria-hidden="true">
            {user?.username?.slice(0, 1).toUpperCase() || 'U'}
          </div>
        </header>

        <section className="profile-card" aria-labelledby="profile-details-title">
          <div className="profile-card-heading">
            <div>
              <span className="profile-section-label">Аккаунт</span>
              <h3 id="profile-details-title">Личные данные</h3>
              <p>Имя пользователя и адрес электронной почты.</p>
            </div>
          </div>

          <form className="profile-form" onSubmit={handleProfileSubmit}>
            <label>
              Имя пользователя
              <input
                type="text"
                name="username"
                autoComplete="username"
                value={username}
                onChange={(event) => setUsername(event.target.value)}
                required
                maxLength={100}
              />
            </label>

            <label>
              Электронная почта
              <input
                type="email"
                name="email"
                autoComplete="email"
                value={email}
                onChange={(event) => setEmail(event.target.value)}
                required
              />
            </label>

            {!emailDeliveryAvailable && <p role="status" className="profile-security-note">Отправка писем пока недоступна. Подтверждение почты и восстановление доступа временно отключены.</p>}
            <p>
              Основной адрес: {user?.email}. {user?.emailVerified ? 'Подтверждён.' : 'Не подтверждён.'}
            </p>
            {!user?.emailVerified && (
              <button type="button" disabled={profileLoading || !emailDeliveryAvailable} onClick={() => void sendVerification(false)}>
                Подтвердить текущий адрес
              </button>
            )}
            {user?.pendingEmail && (
              <div>
                <p>Ожидает подтверждения: {user.pendingEmail}</p>
                <button type="button" disabled={profileLoading || !emailDeliveryAvailable} onClick={() => void sendVerification(true)}>
                  Отправить ссылку на новый адрес ещё раз
                </button>
              </div>
            )}

            {profileError && (
              <p className="profile-feedback profile-feedback--error" role="alert">
                {profileError}
              </p>
            )}

            {profileSuccess && (
              <p className="profile-feedback profile-feedback--success" role="status">
                {profileSuccess}
              </p>
            )}

            <div className="profile-form-actions">
              <button className="profile-submit" type="submit" disabled={profileLoading}>
                {profileLoading ? 'Сохраняем…' : 'Сохранить изменения'}
              </button>
            </div>
          </form>
        </section>

        <section className="profile-card" aria-labelledby="profile-security-title">
          <div className="profile-card-heading">
            <div>
              <span className="profile-section-label">Безопасность</span>
              <h3 id="profile-security-title">Изменение пароля</h3>
              <p>Для подтверждения изменений укажи текущий пароль.</p>
            </div>
          </div>

          <form className="profile-form" onSubmit={handlePasswordSubmit}>
            <label>
              Текущий пароль
              <input
                type="password"
                name="currentPassword"
                autoComplete="current-password"
                value={currentPassword}
                onChange={(event) => setCurrentPassword(event.target.value)}
                required
              />
            </label>

            <label>
              Новый пароль
              <input
                type="password"
                name="newPassword"
                autoComplete="new-password"
                value={newPassword}
                onChange={(event) => setNewPassword(event.target.value)}
                required
              />
            </label>

            <label>
              Подтверждение нового пароля
              <input
                type="password"
                name="confirmPassword"
                autoComplete="new-password"
                value={confirmPassword}
                onChange={(event) => setConfirmPassword(event.target.value)}
                required
              />
            </label>

            {passwordError && (
              <p className="profile-feedback profile-feedback--error" role="alert">
                {passwordError}
              </p>
            )}

            <div className="profile-security-note">
              После смены пароля потребуется войти в аккаунт заново.
            </div>

            <div className="profile-form-actions">
              <button className="profile-submit" type="submit" disabled={passwordLoading}>
                {passwordLoading ? 'Изменяем…' : 'Изменить пароль'}
              </button>
            </div>
          </form>
        </section>
        <section className="profile-card profile-appearance" aria-labelledby="profile-appearance-title">
          <div><span className="profile-section-label">Персонализация</span><h3 id="profile-appearance-title">Внешний вид</h3><p>Выбери комфортную тему оформления для своего рабочего пространства.</p></div>
          <Link className="button-link" to="/settings/appearance">Настроить оформление</Link>
        </section>
      </div>
    </main>
  )
}
