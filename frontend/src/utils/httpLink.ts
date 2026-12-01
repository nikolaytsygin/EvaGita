export function httpHref(value: string): string | null {
  const text = value.trim()
  if (!text || text.length > 2048 || [...text].some(character => character.charCodeAt(0) <= 32 || character.charCodeAt(0) === 127)) return null
  try {
    const url = new URL(/^www\./i.test(text) ? `https://${text}` : text)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : null
  } catch { return null }
}
