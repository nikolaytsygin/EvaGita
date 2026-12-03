import { lazy, Suspense, useState } from 'react'
const DescriptionEditor = lazy(() => import('./DescriptionEditor'))
import DescriptionView from './DescriptionView'
export default function DescriptionField({ title, text, document, onChange }: { title: string; text: string; document?: string | null; onChange: (text: string, document: string | null) => void }) {
  const [open, setOpen] = useState(false)
  // Retain the plain input for legacy drafts; formatted documents use the same rich editor.
  return <div className="description-field"><span>Описание</span>{document ? <div className="description-field-preview"><DescriptionView text={text} document={document} /></div> : <textarea aria-label="Описание" value={text} rows={4} onChange={e => onChange(e.target.value, null)} />}<button type="button" onClick={() => setOpen(true)}>{document ? 'Редактировать описание' : 'Открыть редактор с форматированием'}</button>{open && <Suspense fallback={<p role="status">Загрузка редактора…</p>}><DescriptionEditor title={title || 'Новая задача'} text={text} document={document} onClose={() => setOpen(false)} onSave={(value, doc) => { onChange(value, doc); setOpen(false) }} /></Suspense>}</div>
}
