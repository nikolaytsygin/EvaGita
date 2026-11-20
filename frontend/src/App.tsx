import TaskDetailPage from './pages/TaskDetailPage'
import ProjectDetailPage from './pages/ProjectDetailPage'
import type { ReactNode } from 'react'
import { Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { useAuth } from './hooks/useAuth'
import AppLayout from './components/AppLayout'
import LoginPage from './pages/LoginPage'
import RegisterPage from './pages/RegisterPage'
import PasswordRecoveryPage from './pages/PasswordRecoveryPage'
import VerifyEmailPage from './pages/VerifyEmailPage'
import DashboardPage from './pages/DashboardPage'
import TasksPage from './pages/TasksPage'
import NotificationsPage from './pages/NotificationsPage'
import ProjectsPage from './pages/ProjectsPage'
import TagsPage from './pages/TagsPage'
import AppearancePage from './pages/AppearancePage'
import ProfilePage from './pages/ProfilePage'

function ProtectedRoute({
  children,
}: {
  children: ReactNode
}) {
  const { isAuthenticated, isLoading } = useAuth()

  if (isLoading) return null

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />
  }

  return children
}

function PublicRoute({
  children,
}: {
  children: ReactNode
}) {
  const { isAuthenticated, isLoading } = useAuth()
  const location = useLocation()
  const navigationState = location.state as {
    accountNotice?: string
    logoutError?: string
  } | null
  const hasAccountNotice = Boolean(
    navigationState?.accountNotice || navigationState?.logoutError,
  )

  if (isLoading) return null

  if (isAuthenticated && !hasAccountNotice) {
    return <Navigate to="/dashboard" replace />
  }

  return children
}

export default function App() {
  return (
    <Routes>
      <Route path="/forgot-password" element={<PasswordRecoveryPage key="forgot" reset={false} />} />
      <Route path="/reset-password" element={<PasswordRecoveryPage key="reset" reset />} />
      <Route path="/verify-email" element={<VerifyEmailPage />} />
      <Route
        path="/login"
        element={
          <PublicRoute>
            <LoginPage />
          </PublicRoute>
        }
      />

      <Route
        path="/register"
        element={
          <PublicRoute>
            <RegisterPage />
          </PublicRoute>
        }
      />

      <Route
        element={
          <ProtectedRoute>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/dashboard" element={<DashboardPage />} />
        <Route path="/tasks" element={<TasksPage />} />
        <Route path="/tasks/:id" element={<TaskDetailPage />} />
        <Route path="/projects/:id" element={<ProjectDetailPage />} />
        <Route path="/projects" element={<ProjectsPage />} />
        <Route path="/tags" element={<TagsPage />} />
        <Route path="/notifications" element={<NotificationsPage />} />
        <Route path="/settings" element={<Navigate to="/settings/appearance" replace />} />
        <Route path="/settings/appearance" element={<AppearancePage />} />
        <Route path="/profile" element={<ProfilePage />} />
      </Route>

      <Route
        path="/"
        element={<Navigate to="/dashboard" replace />}
      />

      <Route
        path="*"
        element={<Navigate to="/dashboard" replace />}
      />
    </Routes>
  )
}
