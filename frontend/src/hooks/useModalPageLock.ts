import { useLayoutEffect } from 'react'
let locks = 0
let previous: { height: string; overflow: string; position: string; top: string; width: string; rootHeight: string; rootOverflow: string; x: number; y: number } | null = null
/** Modal top-layer content stays visible while the underlying long page is frozen. */
export function useModalPageLock(active: boolean) {
 useLayoutEffect(() => {
  if (!active) return
  if (locks++ === 0) {
   previous = { height: document.body.style.height, overflow: document.body.style.overflow, position: document.body.style.position, top: document.body.style.top, width: document.body.style.width, rootHeight: document.documentElement.style.height, rootOverflow: document.documentElement.style.overflow, x: window.scrollX, y: window.scrollY }
   document.documentElement.style.height = '100dvh'
   document.documentElement.style.overflow = 'hidden'
   document.body.style.position = 'fixed'
   document.body.style.top = `-${previous.y}px`
   document.body.style.width = '100%'
   document.body.style.height = 'auto'
   document.body.style.overflow = 'hidden'
   window.scrollTo(0, 0)
  }
  return () => {
   if (--locks === 0 && previous) {
    const saved = previous; previous = null
    document.documentElement.style.height = saved.rootHeight
    document.documentElement.style.overflow = saved.rootOverflow
    document.body.style.position = saved.position
    document.body.style.top = saved.top
    document.body.style.width = saved.width
    document.body.style.height = saved.height
    document.body.style.overflow = saved.overflow
    window.scrollTo(saved.x, saved.y)
   }
  }
 }, [active])
}
