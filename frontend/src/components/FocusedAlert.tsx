import { useLayoutEffect, useRef } from 'react'
import Alert, { type AlertProps } from '@mui/material/Alert'

/**
 * A message about the button that was just pressed. Takes the focus when it appears, because the button was
 * switched off while it was working and lost it.
 */
export function FocusedAlert(props: AlertProps) {
  const alert = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => alert.current?.focus(), [])
  return <Alert ref={alert} tabIndex={-1} {...props} />
}
