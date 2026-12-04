import { lazy, Suspense } from 'react'
const DescriptionEditor = lazy(() => import('./DescriptionEditor'))
export default function DescriptionField({ title, text, document, onChange }: { title: string; text: string; document?: string | null; onChange: (text: string, document: string | null) => void }) {
 return <section className="composer-description" aria-label="Описание"><span className="composer-label">Описание</span><Suspense fallback={<p role="status">Загрузка редактора…</p>}><DescriptionEditor inline title={title || 'Новая задача'} text={text} document={document} onClose={() => {}} onSave={onChange} /></Suspense></section>
}
