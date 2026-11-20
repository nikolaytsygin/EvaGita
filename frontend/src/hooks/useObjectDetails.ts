import { useEffect, useState } from 'react'

export function useObjectDetails<T>(id: string | undefined, load: (id: number) => Promise<T>) {
  const [result, setResult] = useState<{ id: string; data: T | null }>()
  const valid = Boolean(id && /^[1-9][0-9]*$/.test(id) && Number.isSafeInteger(Number(id)))

  useEffect(() => {
    if (!id || !valid) return
    let active = true
    void load(Number(id)).then((data) => {
      if (active) setResult({ id, data })
    }).catch(() => {
      if (active) setResult({ id, data: null })
    })
    return () => { active = false }
  }, [id, load, valid])

  const current = result?.id === id ? result : undefined
  return { data: current?.data, unavailable: !valid || current?.data === null }
}
