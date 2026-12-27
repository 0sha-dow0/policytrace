import { useLayoutEffect, useRef, type ReactNode } from 'react'
import Typography from '@mui/material/Typography'
import { useNavigationType } from 'react-router'

/**
 * The main heading and browser tab title of a page. After moving inside the app it takes the focus,
 * so a screen reader announces the new page. On a fresh page load the browser already does that.
 */
export function PageHeading({ title, children }: { title: string; children: ReactNode }) {
  const heading = useRef<HTMLHeadingElement>(null)
  const arrivedInsideApp = useNavigationType() !== 'POP'

  // Together with the new page, not a moment later: in between, nothing would have the focus.
  useLayoutEffect(() => {
    if (arrivedInsideApp) {
      heading.current?.focus()
    }
  }, [arrivedInsideApp])

  return (
    <>
      <title>{`${title} | PolicyTrace`}</title>
      <Typography variant="h1" ref={heading} tabIndex={-1} sx={{ outline: 'none', overflowWrap: 'anywhere' }}>
        {children}
      </Typography>
    </>
  )
}
