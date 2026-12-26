import { useEffect, useState, type ReactNode } from 'react'
import Box from '@mui/material/Box'
import LinearProgress from '@mui/material/LinearProgress'
import Typography from '@mui/material/Typography'

const SHOW_AFTER_MS = 3_000

type Props = {
  /** True while a call has no real answer yet. */
  waiting: boolean
  /** Skip the 3 seconds when the server is already known to be asleep. */
  knownAsleep?: boolean
  /** Shown during those 3 seconds. */
  atFirst?: ReactNode
}

/** Keep this mounted while idle: screen readers only announce text that appears inside an existing region. */
export function WakingMessage({ waiting, knownAsleep = false, atFirst }: Props) {
  const [slow, setSlow] = useState(false)

  useEffect(() => {
    if (!waiting) {
      return
    }
    const timer = setTimeout(() => setSlow(true), SHOW_AFTER_MS)
    return () => {
      clearTimeout(timer)
      setSlow(false)
    }
  }, [waiting])

  const explain = slow || knownAsleep
  return (
    <Box role="status">
      {waiting && !explain && atFirst}
      {waiting && explain && (
        <Box sx={{ display: 'grid', gap: 1.5 }}>
          <Typography>Starting the demo server, this can take about a minute.</Typography>
          <LinearProgress aria-hidden="true" sx={{ borderRadius: 1, height: 6 }} />
        </Box>
      )}
    </Box>
  )
}
