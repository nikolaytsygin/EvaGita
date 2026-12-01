import { Fragment, type ReactNode } from 'react'
import { Link } from 'react-router-dom'

import { httpHref } from '../utils/httpLink'

/** Render text as React nodes; never interpret user input as HTML. */
export default function LinkifiedText({ text, textHref }: { text: string; textHref?: string }) {
  const nodes: ReactNode[] = []
  let offset = 0
  let externalLinks = 0
  const plain = (value: string) => textHref && value ? <Link to={textHref}>{value}</Link> : value
  for (const match of text.matchAll(/(?:https?:\/\/|www\.)[^\s<>"']+/gi)) {
    const raw = match[0]
    if (raw.length > 2048) continue
    let candidate = raw.replace(/[.,!?;:]+$/, '')
    while (candidate.endsWith(')') && candidate.split(')').length > candidate.split('(').length) candidate = candidate.slice(0, -1)
    const href = httpHref(candidate)
    if (!href) continue
    nodes.push(<Fragment key={match.index}>{plain(text.slice(offset, match.index))}<a href={href} target="_blank" rel="noopener noreferrer" className="external-link">{candidate}</a></Fragment>)
    offset = match.index + candidate.length
    externalLinks += 1
  }
  nodes.push(<Fragment key="tail">{plain(text.slice(offset))}</Fragment>)
  return <>{nodes}{textHref && externalLinks > 0 && <Link className="task-open-link" to={textHref} aria-label={`Открыть задачу «${text}»`}>Открыть задачу</Link>}</>
}
