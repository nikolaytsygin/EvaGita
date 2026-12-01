import { useEffect, useRef } from 'react'
import { httpHref } from '../utils/httpLink'

export default function HttpUrlInput({ value, label, onChange }: { value: string; label: string; onChange: (value: string) => void }) {
  const input = useRef<HTMLInputElement>(null)
  useEffect(() => {
    input.current?.setCustomValidity(!value || httpHref(value) ? '' : 'Укажите HTTP/HTTPS-ссылку без логина и пароля')
  }, [value])
  return <input ref={input} type="url" maxLength={2048} placeholder="https://…" aria-label={label} value={value}
    onChange={event => onChange(event.target.value)} />
}
