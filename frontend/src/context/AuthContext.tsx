import { useEffect, useRef, useState, type ReactNode } from 'react'
import { getCurrentUser, login as loginRequest, logout as logoutRequest, register as registerRequest } from '../api/auth'
import type { AuthContextValue, User } from '../types/auth'
import { clearCsrfToken } from '../api/client'
import { AuthContext } from './AuthContextValue'

interface AuthProviderProps {
  children: ReactNode
}

export function AuthProvider({ children }: AuthProviderProps) {
  const [user, setUser] = useState<User | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const bootstrapPromise = useRef<Promise<void> | null>(null)

  useEffect(() => {
    bootstrapPromise.current = getCurrentUser()
      .then(setUser)
      .catch(() => setUser(null))
      .finally(() => setIsLoading(false))
  }, [])

  const login = async (
    email: string,
    password: string,
    captchaToken?: string
  ) => {
    const response = await loginRequest({
      email,
      password,
      captchaToken,
    })

    setUser(response)
  }

  const register = async (
    username: string,
    email: string,
    password: string
  ) => {
    await registerRequest({
      username,
      email,
      password,
    })
  }

  const logout = async () => {
    try {
      if (bootstrapPromise.current) await bootstrapPromise.current
      await logoutRequest()
    } finally {
      clearCsrfToken()
      setUser(null)
    }
  }

  const value: AuthContextValue = {
    user,
    isAuthenticated: Boolean(user),
    updateUser: setUser,
    isLoading,
    login,
    register,
    logout,
  }

  return (
    <AuthContext.Provider value={value}>
      {children}
    </AuthContext.Provider>
  )
}
