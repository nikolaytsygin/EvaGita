import { useLayoutEffect, useState, type ReactNode } from 'react'
import { useLocation } from 'react-router-dom'
import { useAuth } from '../hooks/useAuth'
import { ThemeContext, type Theme } from './ThemeContextValue'

const defaultTheme: Theme = 'summer-evening'

function readTheme(key: string | null): Theme {
  if (!key) return defaultTheme
  const stored = localStorage.getItem(key)
  if (stored === 'deep-night' || stored === 'summer-evening' || stored === 'moon-landscape' || stored === 'new-day') return stored
  const legacy = localStorage.getItem('evagita_theme')
  return legacy === 'light' ? 'new-day' : legacy === 'dark' ? 'deep-night' : defaultTheme
}

export function ThemeProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth()
  const storageKey = user ? `evagita.theme.${user.id}` : null
  return <AccountTheme key={storageKey} storageKey={storageKey}>{children}</AccountTheme>
}

function AccountTheme({ children, storageKey }: { children: ReactNode; storageKey: string | null }) {
  const { pathname, key } = useLocation()
  const [savedTheme, setSavedTheme] = useState(() => readTheme(storageKey))
  const [preview, setPreview] = useState<{ key: string; theme: Theme } | null>(null)
  const [previousLocation, setPreviousLocation] = useState(key)
  if (previousLocation !== key) {
    setPreviousLocation(key)
    setPreview(null)
  }
  const theme = (pathname === '/settings/appearance' || pathname === '/profile') && preview?.key === key ? preview.theme : savedTheme

  useLayoutEffect(() => {
    document.documentElement.dataset.theme = theme
  }, [theme])

  return (
    <ThemeContext.Provider value={{
      theme,
      savedTheme,
      previewTheme: (theme) => setPreview({ key, theme }),
      saveTheme: () => {
        if (!storageKey) return
        localStorage.setItem(storageKey, theme)
        setSavedTheme(theme)
        setPreview(null)
      },
    }}>
      {children}
    </ThemeContext.Provider>
  )
}
