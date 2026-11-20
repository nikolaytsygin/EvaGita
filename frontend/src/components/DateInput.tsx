/** Preserve the native accessible picker and ISO value while displaying the agreed date format. */
export default function DateInput({ value, onChange, label }: { value: string; onChange: (value: string) => void; label: string }) {
  return <span className="date-input">
    <input aria-label={label} type="date" value={value} onChange={(event) => onChange(event.target.value)} />
    <span className="date-input-value" aria-hidden="true">{value ? value.split('-').reverse().join('.') : 'дд.мм.гггг'}</span>
  </span>
}
