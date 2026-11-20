import { NavLink } from 'react-router-dom'
import { useTheme } from '../hooks/useTheme'
import type { Theme } from '../context/ThemeContextValue'
import './appearance.css'

const themes: { id: Theme; name: string; description: string }[] = [
  { id: 'deep-night', name: 'Глубокая ночь', description: 'Сосредоточенность и спокойствие. Тёмная, контрастная тема с бирюзовыми акцентами.' },
  { id: 'summer-evening', name: 'Летний вечер', description: 'Уютная и сбалансированная атмосфера. Тёплая вечерняя тема для комфортной работы.' },
  { id: 'moon-landscape', name: 'Лунный пейзаж', description: 'Гармония и лёгкость. Светлая, серебристая тема с мягкими оттенками.' },
  { id: 'new-day', name: 'Новый день', description: 'Энергия и новые возможности. Светлая, почти белая тема с чистыми и мягкими оттенками.' },
]

export function AppearanceSettings({ compact = false }: { compact?: boolean }) {
  const { theme, savedTheme, previewTheme, saveTheme } = useTheme()

  return (
    <section className={compact ? 'appearance-settings appearance-settings--compact' : 'appearance-settings'}>
        {compact ? <><h3>Оформление</h3><p>Выбери тему оформления интерфейса.</p></> : <h1>Внешний вид</h1>}
        <fieldset className="appearance-grid">
          <legend>Тема оформления</legend>
          {themes.map(({ id, name, description }) => (
            <label className="appearance-option" key={id}>
              <input type="radio" name="theme" checked={theme === id} onChange={() => previewTheme(id)} />
              <span className={`theme-swatch theme-swatch--${id}`} aria-hidden="true" /><strong>{name}</strong>
              <span>{description}</span>
              {savedTheme === id && <span>Сохранённая тема</span>}
            </label>
          ))}
        </fieldset>
        <div className="appearance-actions">
          <button type="button" disabled={theme === savedTheme} onClick={saveTheme}>Сохранить</button>
          <button type="button" disabled={theme === savedTheme} onClick={() => previewTheme(savedTheme)}>Отмена</button>
          <span role={compact ? undefined : 'status'} aria-live="polite">{theme === savedTheme ? 'Тема сохранена' : 'Предварительный просмотр'}</span>
        </div>
    </section>
  )
}

export default function AppearancePage() {
  return <main className="workspace-page appearance-page"><nav aria-label="Разделы настроек"><NavLink to="/settings/appearance">Внешний вид</NavLink></nav><AppearanceSettings /></main>
}
