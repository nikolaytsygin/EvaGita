import { createContext } from 'react'

export type Theme = 'deep-night' | 'summer-evening' | 'moon-landscape' | 'new-day'

export interface ThemeContextValue {
  theme: Theme
  savedTheme: Theme
  previewTheme: (theme: Theme) => void
  saveTheme: () => void
}

export const ThemeContext = createContext<ThemeContextValue | undefined>(undefined)
