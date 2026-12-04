import type { JSONContent } from '@tiptap/react'
export const fonts = ['Golos Text', 'Arial', 'Georgia'] as const
export const sizes = ['14px', '16px', '18px', '20px', '24px'] as const
export function initialDocument(text: string, document?: string | null): JSONContent {
  const parsed = readDocument(document); if (parsed) return parsed
  return { type: 'doc', content: text.split('\n').map(line => ({ type: 'paragraph', ...(line ? { content: [{ type: 'text', text: line }] } : {}) })) }
}
export function plainText(node: JSONContent): string {
  let value = ''
  const visit = (n: JSONContent) => { if (n.type === 'text') value += n.text || ''; if (n.type === 'hardBreak') value += '\n'; n.content?.forEach(visit); if (['paragraph', 'heading', 'codeBlock', 'horizontalRule'].includes(n.type || '')) value += '\n' }
  visit(node); return value.endsWith('\n') ? value.slice(0, -1) : value
}

export function readDocument(raw?: string | null): JSONContent | null {
  try {
    if (!raw || raw.length > 200000) return null
    const root = JSON.parse(raw); let count = 0
    const valid = (node: JSONContent, depth: number): boolean => Boolean(node && typeof node === 'object' && depth <= 30 && ++count <= 20000 && ['doc','paragraph','heading','text','hardBreak','horizontalRule','bulletList','orderedList','listItem','taskList','taskItem','blockquote','codeBlock'].includes(node.type || '') && (node.text === undefined || typeof node.text === 'string') && (node.content === undefined || Array.isArray(node.content) && node.content.every(n => valid(n, depth + 1))) && (node.marks === undefined || Array.isArray(node.marks) && node.marks.every(m => m && typeof m.type === 'string')))
    return root?.type === 'doc' && valid(root, 0) ? root : null
  } catch { return null }
}

/** Persist the supported document contract, not editor-only link metadata. */
export function serializeDocument(node: JSONContent): string {
  const encode = (value: JSONContent): JSONContent => ({ ...value,
    ...(value.content ? { content: value.content.map(encode) } : {}),
    ...(value.marks ? { marks: value.marks.map(mark => mark.type === 'link' ? { ...mark, attrs: Object.fromEntries(Object.entries(mark.attrs || {}).filter(([key]) => key !== 'title')) } : mark) } : {}),
  })
  return JSON.stringify(encode(node))
}
