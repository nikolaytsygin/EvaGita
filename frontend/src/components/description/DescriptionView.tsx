import { Fragment, type ReactNode, type CSSProperties } from 'react'
import type { JSONContent } from '@tiptap/react'
import LinkifiedText from '../LinkifiedText'
import { httpHref } from '../../utils/httpLink'
import { fonts, sizes, readDocument } from './document'
import './description-editor.css'
// Deliberate React allowlist: stored JSON is never inserted as HTML or arbitrary styles.
function render(node: JSONContent, depth = 0): ReactNode {
  if (depth > 30) return null
  const content = node.content?.map((n, i) => <Fragment key={i}>{render(n, depth + 1)}</Fragment>)
  if (node.type === 'text') {
    let value: ReactNode = <LinkifiedText text={node.text || ''} />
    const linked = node.marks?.find(m => m.type === 'link')
    if (linked) { const href = typeof linked.attrs?.href === 'string' && httpHref(linked.attrs.href); value = href ? <a href={href} target="_blank" rel="noopener noreferrer">{node.text}</a> : node.text }
    for (const mark of node.marks || []) {
      switch (mark.type) {
        case 'bold': value = <strong>{value}</strong>; break
        case 'italic': value = <em>{value}</em>; break
        case 'underline': value = <u>{value}</u>; break
        case 'strike': value = <s>{value}</s>; break
        case 'code': value = <code>{node.text}</code>; break
        case 'textStyle': { const style: CSSProperties = {}; if (fonts.includes(mark.attrs?.fontFamily)) style.fontFamily = mark.attrs?.fontFamily; if (sizes.includes(mark.attrs?.fontSize)) style.fontSize = mark.attrs?.fontSize; value = <span style={style}>{value}</span>; break }
      }
    }
    return value
  }
  switch (node.type) {
    case 'doc': return content
    case 'paragraph': return <p>{content || <br />}</p>
    case 'heading': return node.attrs?.level === 3 ? <h3>{content}</h3> : <h2>{content}</h2>
    case 'bulletList': return <ul>{content}</ul>
    case 'orderedList': return <ol start={Number.isSafeInteger(node.attrs?.start) ? node.attrs?.start : 1}>{content}</ol>
    case 'listItem': return <li>{content}</li>
    case 'taskList': return <ul data-type="taskList">{content}</ul>
    case 'taskItem': return <li data-type="taskItem"><span className="document-check" role="img" aria-label={node.attrs?.checked ? 'Выполнено' : 'Не выполнено'}>{node.attrs?.checked ? '✓' : ''}</span><div>{content}</div></li>
    case 'blockquote': return <blockquote>{content}</blockquote>
    case 'codeBlock': return <pre><code>{content}</code></pre>
    case 'hardBreak': return <br />
    case 'horizontalRule': return <hr />
    default: return null
  }
}
export default function DescriptionView({ text, document }: { text: string | null; document?: string | null }) {
  const value = readDocument(document)
  return value ? <div className="detail-description rich-description rich-document">{render(value)}</div> : <p className="detail-description"><LinkifiedText text={text || ''} /></p>
}
