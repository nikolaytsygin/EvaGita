import { useEffect, useRef } from 'react'
import { httpHref } from '../utils/httpLink'

export default function HttpUrlInput({ value, label, onChange, autoFocus = false, disabled = false }: { value: string; label: string; onChange: (value: string) => void; autoFocus?: boolean; disabled?: boolean }) {
  const input = useRef<HTMLInputElement>(null)
  useEffect(() => {
    input.current?.setCustomValidity(!value || httpHref(value) ? '' : 'Укажите HTTP/HTTPS-ссылку без логина и пароля')
  }, [value])
  return <input ref={input} autoFocus={autoFocus} disabled={disabled} type="url" maxLength={2048} placeholder="https://…" aria-label={label} value={value}
    onChange={event => onChange(event.target.value)} />
}
