import { useLayoutEffect, useState, type ReactNode } from 'react'
import { useAuth } from '../hooks/useAuth'
import { ThemeContext, type Theme } from './ThemeContextValue'

function readTheme(key: string): Theme {
  try {
    const stored = localStorage.getItem(key) ?? localStorage.getItem('evagita_theme')
    return stored === 'light' || stored === 'new-day' || stored === 'moon-landscape' ? 'light' : 'dark'
  } catch {
    return 'dark'
  }
}

export function ThemeProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth()
  const storageKey = user ? `evagita.theme.${user.id}` : 'evagita.theme.guest'
  return <AccountTheme key={storageKey} storageKey={storageKey}>{children}</AccountTheme>
}

function AccountTheme({ children, storageKey }: { children: ReactNode; storageKey: string }) {
  const [theme, setTheme] = useState(() => readTheme(storageKey))

  useLayoutEffect(() => {
    document.documentElement.dataset.theme = theme
    try {
      localStorage.setItem(storageKey, theme)
    } catch {
      // Theme switching remains available when browser storage is restricted.
    }
  }, [theme, storageKey])

  return (
    <ThemeContext.Provider value={{ theme, toggleTheme: () => setTheme((current) => current === 'dark' ? 'light' : 'dark') }}>
      {children}
    </ThemeContext.Provider>
  )
}
