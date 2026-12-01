import LinkifiedText from '../components/LinkifiedText'
import { Link } from 'react-router-dom'
import { useCallback, useEffect, useState } from 'react'
import {
  getNotifications,
  getUnreadNotificationsCount,
  markNotificationAsRead,
  markAllNotificationsAsRead,
} from '../api/notifications'
import type { Notification } from '../types/notification'

type NotificationFilter = 'ALL' | 'UNREAD'

const notificationTypeLabels: Record<string, string> = {
  TASK_CREATED: 'Задача создана',
  TASK_UPDATED: 'Задача обновлена',
  TASK_COMPLETED: 'Задача завершена',
  TASK_OVERDUE: 'Задача просрочена',
}

const notificationDateFormatter = new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
  timeZone: 'Europe/Moscow',
})

export default function NotificationsPage() {

  const [notifications, setNotifications] = useState<Notification[]>([])
  const [unreadCount, setUnreadCount] = useState(0)
  const [filter, setFilter] = useState<NotificationFilter>('ALL')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const loadNotifications = useCallback(async () => {
    try {
      setLoading(true)
      setError('')

      const [data, count] = await Promise.all([
        getNotifications(),
        getUnreadNotificationsCount(),
      ])

      setNotifications(data)
      setUnreadCount(count)
    } catch {
      setError('Не удалось загрузить уведомления.')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    const load = async () => {
      await loadNotifications()
    }

    void load()
  }, [loadNotifications])

  const handleMarkAsRead = async (id: number) => {
    try {
      const updated = await markNotificationAsRead(id)

      setNotifications((current) =>
        current.map((notification) =>
          notification.id === updated.id ? updated : notification,
        ),
      )

      setUnreadCount((current) => Math.max(0, current - 1))
    } catch {
      setError('Не удалось отметить уведомление как прочитанное.')
    }
  }

  const markAllAsRead = async () => {
    setLoading(true)
    try {
      await markAllNotificationsAsRead()
      await loadNotifications()
    } catch {
      setError('Не удалось отметить все уведомления как прочитанные.')
    } finally {
      setLoading(false)
    }
  }

  const visibleNotifications =
    filter === 'UNREAD'
      ? notifications.filter((notification) => !notification.read)
      : notifications

  return (
    <main className="notifications-page workspace-page">


      <section className="notifications-content workspace-page-inner">
        <header className="notifications-header">
          <div>
            <h1>Уведомления</h1>
            <p>Следите за изменениями в задачах.</p>
          </div>

          <strong className="unread-count visually-hidden">
            Непрочитанных: {unreadCount}
          </strong>
          <button type="button" disabled={loading || unreadCount === 0} onClick={() => void markAllAsRead()}>
            Отметить все как прочитанные
          </button>
        </header>

        {error && <div className="form-error"><p>{error}</p><button type="button" onClick={() => void loadNotifications()}>Повторить</button></div>}

        <section className="notification-filters">
          <button
            type="button"
            className={filter === 'ALL' ? 'active' : ''}
            onClick={() => setFilter('ALL')}
            aria-pressed={filter === 'ALL'}
          >
            Все
          </button>

          <button
            type="button"
            className={filter === 'UNREAD' ? 'active' : ''}
            onClick={() => setFilter('UNREAD')}
            aria-pressed={filter === 'UNREAD'}
          >
            Непрочитанные {unreadCount > 0 && <span className="unread-tab-count">{unreadCount}</span>}
          </button>
        </section>

        {loading ? (
          <p>Загружаем уведомления…</p>
        ) : visibleNotifications.length === 0 ? (
          <p>{filter === 'UNREAD' ? 'Непрочитанных уведомлений нет.' : 'Уведомлений пока нет.'}</p>
        ) : (
          <section className="notifications-list">
            {visibleNotifications.map((notification) => (
              <article
                key={notification.id}
                className={`notification-card ${
                  notification.read ? 'read' : 'unread'
                }`}
              >
                {notification.read ? <span className="notification-dot" aria-label="Прочитано" /> : <button className="notification-dot notification-dot--unread" type="button" aria-label="Отметить прочитанным" onClick={() => void handleMarkAsRead(notification.id)} />}
                <div className="notification-main">
                  <div className="notification-top">
                    <span className="notification-type">
                      {notificationTypeLabels[notification.type] ??
                        notification.type}
                    </span>

                    {typeof notification.taskId === "number" && Number.isSafeInteger(notification.taskId) && notification.taskId > 0 && (
                    <Link to={`/tasks/${notification.taskId}`}>Открыть задачу</Link>
                  )}
                  </div>

                  <p><LinkifiedText text={notification.message} /></p>

                </div>

                  <time dateTime={notification.createdAt}>
                    {notificationDateFormatter.format(new Date(notification.createdAt))}
                  </time>
              </article>
            ))}
          </section>
        )}
      </section>
    </main>
  )
}
