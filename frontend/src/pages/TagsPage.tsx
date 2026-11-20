import UiIcon from '../components/UiIcon'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import {
  createTag,
  deleteTag,
  getTags,
  updateTag,
} from '../api/tags'
import { getTasks } from '../api/tasks'
import type { Tag } from '../types/tag'

export default function TagsPage() {
  const [tags, setTags] = useState<Tag[]>([])
  const [name, setName] = useState('')
  const [editing, setEditing] = useState<Tag | null>(null)
  const [color, setColor] = useState('')
  const [description, setDescription] = useState('')
  const [colorFilter, setColorFilter] = useState('all')
  const [counts, setCounts] = useState<Map<number, number>>()
  const [search, setSearch] = useState('')
  const [order, setOrder] = useState('asc')
  const [view, setView] = useState('list')
  const dialog = useRef<HTMLDialogElement>(null)
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')

  const loadTags = async () => {
    try {
      setError('')
      const data = await getTags()
      setTags(data)
    } catch {
      setError('Не удалось загрузить теги.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    const load = async () => {
      await loadTags()
      try {
        const tasks = await getTasks()
        const links = new Map<number, number>()
        for (const task of tasks) for (const tag of task.tags) {
          links.set(tag.id, (links.get(tag.id) ?? 0) + 1)
        }
        setCounts(links)
      } catch {
        setError('Не удалось загрузить количество связанных задач.')
      }
    }

    void load()
  }, [])

  const openEditor = (tag: Tag | null) => {
    setEditing(tag)
    setName(tag?.name ?? '')
    setColor(tag?.color ?? '')
    setDescription(tag?.description ?? '')
    setError('')
    dialog.current?.showModal()
  }

  const closeEditor = () => {
    if (saving || ((name !== (editing?.name ?? '') || color !== (editing?.color ?? '') || description !== (editing?.description ?? '')) &&
        !window.confirm('Закрыть форму и потерять изменения?'))) return
    dialog.current?.close()
  }

  const saveTag = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!name.trim()) return
    setSaving(true)
    setError('')
    try {
      const request = { name: name.trim(), color: color || undefined, description: description.trim() }
      const saved = editing ? await updateTag(editing.id, request) : await createTag(request)
      setTags((current) => editing
        ? current.map((tag) => tag.id === saved.id ? saved : tag)
        : [...current, saved])
      dialog.current?.close()
    } catch {
      setError('Не удалось сохранить тег.')
    } finally {
      setSaving(false)
    }
  }

  const handleDelete = async (id: number) => {
    if (!window.confirm('Удалить этот тег?')) {
      return
    }

    try {
      setError('')
      await deleteTag(id)
      setTags((current) => current.filter((tag) => tag.id !== id))
    } catch {
      setError('Не удалось удалить тег.')
    }
  }

  const visibleTags = tags.filter((tag) => tag.name.toLowerCase().includes(search.trim().toLowerCase()))
    .filter((tag) => colorFilter === 'all' || Boolean(tag.color) === (colorFilter === 'colored'))
    .sort((first, second) => (order === 'asc' ? 1 : -1) * first.name.localeCompare(second.name, 'ru'))

  return (
    <main className="tasks-page workspace-page">
      <header className="page-hero"><div><h1>Теги</h1><p>Цветовые ориентиры для ваших задач.</p></div>
      <button className="primary-action" type="button" onClick={() => openEditor(null)}>Новый тег</button></header>
      <dialog ref={dialog} className="task-editor" aria-labelledby="tag-editor-title"
        onCancel={(event) => { event.preventDefault(); closeEditor() }}>
        <h2 id="tag-editor-title">{editing ? 'Редактирование тега' : 'Новый тег'}</h2>
        <form onSubmit={saveTag}>
          <label>Название тега<input value={name} onChange={(event) => setName(event.target.value)} required /></label>
          <fieldset className="tag-palette"><legend>Цвет тега</legend>
            {['#00A896', '#4C9AFF', '#8B7BDA', '#D977A8', '#E4866A', '#D4AF52', '#74AD76', '#56AEB9', '#A38B76', '#8795A8', '#B56D77', '#B6B7BB'].map((swatch) => (
              <button key={swatch} type="button" aria-label={`Цвет ${swatch}`} aria-pressed={color === swatch} style={{ backgroundColor: swatch }} onClick={() => setColor(swatch)} />
            ))}
          </fieldset>
          <label>Цвет HEX<input value={color} onChange={(event) => setColor(event.target.value)}
            pattern="#[0-9a-fA-F]{6}" placeholder="#008577" /></label>
          <label>Описание<textarea value={description} maxLength={1000} onChange={(event) => setDescription(event.target.value)} /></label>
          {error && <p className="form-error" role="alert">{error}</p>}
          <button type="submit" disabled={saving || !name.trim()}>Сохранить</button>
          <button type="button" disabled={saving} onClick={closeEditor}>Отмена</button>
        </form>
      </dialog>
      <section className="tag-toolbar" aria-label="Управление списком тегов">
        <label className="tag-search"><span className="visually-hidden">Поиск тегов</span><input type="search" placeholder="⌕  Найти тег…" value={search} onChange={(event) => setSearch(event.target.value)} /></label>
        <details className="tag-view-options"><summary aria-label="Настроить представление тегов"><UiIcon name="filter" /></summary><div>
          <label>Цвет<select value={colorFilter} onChange={(event) => setColorFilter(event.target.value)}><option value="all">Все теги</option><option value="colored">С цветом</option><option value="plain">Без цвета</option></select></label>
          <label>Сортировка<select value={order} onChange={(event) => setOrder(event.target.value)}><option value="asc">По имени А–Я</option><option value="desc">По имени Я–А</option></select></label>
          <label>Представление<select value={view} onChange={(event) => setView(event.target.value)}><option value="list">Список</option><option value="grid">Сетка</option></select></label>
        </div></details>
      </section>
      {error && <p className="form-error">{error}</p>}
      <section aria-label="Ваши теги" className={view === 'grid' ? 'entity-grid' : undefined}>
        {loading ? <p role="status">Загрузка тегов…</p> : visibleTags.length === 0 && <p>Теги не найдены.</p>}
        {visibleTags.map((tag) => (
          <article className="task-card entity-card tag-card" key={tag.id}>
            <h2><span className="tag-name-pill" style={tag.color ? { backgroundColor: `${tag.color}22`, borderColor: `${tag.color}66` } : undefined}>{tag.color && <i aria-hidden="true" style={{ backgroundColor: tag.color }} />}{tag.name}</span></h2>
            <p className="tag-description">{tag.description || 'Без описания'}</p>
            {counts && <span className="visually-hidden">Связанных задач: {counts.get(tag.id) ?? 0}</span>}
            <div className="task-actions">
              <button type="button" aria-label={`Изменить тег «${tag.name}»`} onClick={() => openEditor(tag)}><UiIcon name="edit" /></button>
              <button type="button" aria-label={`Удалить тег «${tag.name}»`} onClick={() => void handleDelete(tag.id)}><UiIcon name="delete" /></button>
            </div>
          </article>
        ))}
      </section>
    </main>
  )
}
