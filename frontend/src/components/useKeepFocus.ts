import { useEffect, type RefObject } from 'react'

const HEADING = 'h1[tabindex="-1"], h2[tabindex="-1"]'

/**
 * When an update removes the element that has the focus, for example a "Try again" button that worked, the
 * browser leaves the focus nowhere. With a keyboard or a screen reader, that means starting again at the top
 * of the page. Here the nearest heading takes the focus instead. A button that was only switched off while it
 * was working gets it back.
 */
export function useKeepFocus(area: RefObject<HTMLElement | null>) {
  useEffect(() => {
    const root = area.current
    if (!root) {
      return
    }
    let last: Element | null = null
    let around: Element[] = []
    let wasSwitchedOff = false

    const remember = ({ target }: Event) => {
      last = target as Element
      around = ancestors(last)
      wasSwitchedOff = false
    }
    const forget = () => {
      last = null
    }
    // Runs after an update is complete, so anything that asked for the focus itself already has it.
    const check = () => {
      // Noted at once: the browser takes the focus away from a button that is switched off, but a moment later.
      if (last?.isConnected && last.matches(':disabled')) {
        wasSwitchedOff = true
        return
      }
      const somethingHasIt = document.activeElement !== null && document.activeElement !== document.body
      const behindDialog = root.closest('[aria-hidden=true]') !== null
      if (!last || somethingHasIt || behindDialog) {
        return
      }
      if (!last.isConnected) {
        const place = around.find((element) => element.isConnected && element.querySelector(HEADING))
        place?.querySelector<HTMLElement>(HEADING)?.focus()
      } else if (wasSwitchedOff && last instanceof HTMLElement) {
        last.focus()
      }
    }

    const updates = new MutationObserver(check)
    updates.observe(root, { childList: true, subtree: true, attributes: true, attributeFilter: ['disabled'] })
    root.addEventListener('focusin', remember)
    // Someone who clicks elsewhere has left on purpose.
    document.addEventListener('pointerdown', forget, true)
    return () => {
      updates.disconnect()
      root.removeEventListener('focusin', remember)
      document.removeEventListener('pointerdown', forget, true)
    }
  }, [area])
}

function ancestors(element: Element): Element[] {
  const parent = element.parentElement
  return parent ? [parent, ...ancestors(parent)] : []
}
