import { useEffect, useState, type FormEvent } from 'react'
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../hooks/useAuth'
import UiIcon from './UiIcon'
import ActionMenu from './ActionMenu'
import Calendar from './calendar/Calendar'
import DailyNotes from './daily-notes/DailyNotes'
import { getDashboard } from '../api/dashboard'
import '../pages/dashboard.css'
import { getUnreadNotificationsCount } from '../api/notifications'

type IconName = 'dashboard' | 'tasks' | 'projects' | 'tags' | 'notifications' | 'search' | 'profile'
function Icon({ name }: { name: IconName }) { const paths: Record<IconName, string> = { dashboard: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z', tasks: 'M5 5h14M5 12h14M5 19h9M3 5h.01M3 12h.01M3 19h.01', projects: 'M4 6h6l2 2h8v10H4z', tags: 'M4 5h7l8 8-6 6-9-9zM8 9h.01', notifications: 'M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4', search: 'm20 20-4.5-4.5M10.5 18a7.5 7.5 0 1 1 0-15 7.5 7.5 0 0 1 0 15z', profile: 'M20 21a8 8 0 0 0-16 0M12 13a4 4 0 1 0 0-8 4 4 0 0 0 0 8z' }; return <svg className="shell-icon" viewBox="0 0 24 24" aria-hidden="true"><path d={paths[name]} fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" /></svg> }
const navItems = [['/dashboard', 'Обзор', 'dashboard'], ['/tasks', 'Задачи', 'tasks'], ['/projects', 'Проекты', 'projects'], ['/tags', 'Теги', 'tags'], ['/notifications', 'Уведомления', 'notifications']] as const

export default function AppLayout() {
  const { logout, user } = useAuth()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [searchOpen, setSearchOpen] = useState(false)
  const [unreadCount, setUnreadCount] = useState(0)
  const [businessDate, setBusinessDate] = useState('')
  const [calendarError, setCalendarError] = useState(false)
  const showWorkspaceTools = pathname !== '/profile' && !pathname.startsWith('/settings')

  useEffect(() => {
    let active = true
    void getUnreadNotificationsCount().then((count) => {
      if (active) setUnreadCount(count)
    }).catch(() => {
      if (active) setUnreadCount(0)
    })
    return () => { active = false }
  }, [pathname])

  useEffect(() => {
    if (!showWorkspaceTools) return
    let active = true
    void getDashboard().then((dashboard) => {
      if (active) {
        setBusinessDate(dashboard.businessDate)
        setCalendarError(false)
      }
    }).catch(() => {
      if (active) setCalendarError(true)
    })
    return () => { active = false }
  }, [showWorkspaceTools])

  const handleLogout = async () => {
    try {
      await logout()
      navigate('/login')
    } catch {
      navigate('/login', { state: { logoutError: 'Серверное завершение сессии не подтверждено.' } })
    }
  }

  return (
    <div className="app-shell">
      <header className="app-header">
        <nav className="workspace-nav" aria-label="Основная навигация">
          {navItems.map(([path, label, icon]) => (
            <NavLink key={path} to={path}>
              <Icon name={icon} />
              <span>{label}</span>
              {icon === 'notifications' && unreadCount > 0 && <b className="notification-badge">{unreadCount}</b>}
            </NavLink>
          ))}
        </nav>
        <div className="header-actions">
          <div className="global-search">
          <button className="search-toggle" type="button" aria-label="Открыть поиск задач" aria-expanded={searchOpen} onClick={() => setSearchOpen(!searchOpen)}><Icon name="search" /></button>
          {searchOpen &&           <form className="header-search" role="search" onSubmit={(event: FormEvent<HTMLFormElement>) => {
            event.preventDefault()
            const query = String(new FormData(event.currentTarget).get('search') ?? '').trim()
            navigate(query ? `/tasks?search=${encodeURIComponent(query)}` : '/tasks')
          }}>
            <input name="search" type="search" aria-label="Поиск задач по всему приложению" placeholder="Поиск задач" />
            <button type="submit" aria-label="Найти задачи"><Icon name="search" /></button>
          </form>}
          </div>
          <NavLink to="/dashboard" className="brand-link">EvaGita</NavLink>
          <ActionMenu label="Меню аккаунта" className="account-menu" trigger={<span className="avatar-initial">{user?.username?.slice(0, 1).toUpperCase() || 'A'}</span>}>
            <NavLink to="/profile"><Icon name="profile" />Профиль</NavLink>
            <NavLink to="/settings/appearance"><UiIcon name="settings" />Настройки</NavLink>
            <button type="button" onClick={() => { void handleLogout() }}><UiIcon name="logout" />Выйти</button>
          </ActionMenu>
        </div>
      </header>
      <div className={showWorkspaceTools ? 'app-workspace' : 'app-content'}>
        <div className="app-content"><Outlet context={{ businessDate }} /></div>
        {showWorkspaceTools && (
          <aside className="workspace-tools" aria-label="Календарь и ежедневные заметки">
            {businessDate ? <Calendar businessDate={businessDate} /> :
              <p role={calendarError ? 'alert' : 'status'}>{calendarError ? 'Не удалось загрузить дату календаря.' : 'Загрузка календаря…'}</p>}
            <DailyNotes />
          </aside>
        )}
      </div>
    </div>
  )
}
