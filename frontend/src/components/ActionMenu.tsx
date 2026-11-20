import { useEffect, useId, useRef, useState, type ReactNode } from 'react'

export default function ActionMenu({ label, trigger, children, className = '' }: {
  label: string; trigger: ReactNode; children: ReactNode; className?: string
}) {
  const [position, setPosition] = useState({ top: 0, left: 0 })
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const button = useRef<HTMLButtonElement>(null)
  const id = useId()
  useEffect(() => {
    if (!open) return
    const dismiss = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') { setOpen(false); button.current?.focus() }
    }
    document.addEventListener('pointerdown', dismiss)
    document.addEventListener('keydown', escape)
    return () => { document.removeEventListener('pointerdown', dismiss); document.removeEventListener('keydown', escape) }
  }, [open])
  return <div ref={root} className={`action-menu ${className}`}>
    <button ref={button} type="button" className="action-menu-trigger" aria-label={label}
      aria-expanded={open} aria-controls={open ? id : undefined} onClick={() => {
        const rect = button.current?.getBoundingClientRect()
        if (rect) setPosition({ top: Math.min(rect.bottom + 6, window.innerHeight - 150), left: Math.max(10, Math.min(rect.right - 180, window.innerWidth - 190)) })
        setOpen(!open)
      }}>{trigger}</button>
    {open && <div id={id} className="action-menu-panel" style={position} aria-label={label} onClick={(event) => {
      if ((event.target as HTMLElement).closest('button, a')) { button.current?.focus(); setOpen(false) }
    }}>{children}</div>}
  </div>
}
