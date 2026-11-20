type Name = 'edit' | 'delete' | 'settings' | 'logout' | 'filter'
const paths: Record<Name, string> = {
  edit: 'm15 4 5 5M4 20l5-1L21 7a2 2 0 0 0-5-5L4 14z',
  delete: 'M4 6h16M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7M14 10v7',
  settings: 'm9 3-1 3-3 1-2 4 2 2v4l4 2 2-1 4 1 2-3 3-1 1-4-2-2-1-4-4-2zM15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0',
  logout: 'M10 4H4v16h6M13 8l4 4-4 4M8 12h13',
  filter: 'M3 4h18l-7 8v7l-4 2v-9z',
}
export default function UiIcon({ name }: { name: Name }) {
  return <svg className="ui-icon" viewBox="0 0 24 24" aria-hidden="true"><path d={paths[name]} fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" /></svg>
}
