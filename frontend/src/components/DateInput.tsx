/** Keep the native date picker and its visible value together, including while focused. */
export default function DateInput({ value, onChange, label }: { value: string; onChange: (value: string) => void; label: string }) {
  return <span className="date-input">
    <input aria-label={label} type="date" value={value} onChange={(event) => onChange(event.target.value)} />
  </span>
}
