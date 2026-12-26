import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'

type Props = { id: string; title: string; note?: ReactNode; children: ReactNode }

/** A part of a page with its own heading and, if it helps, one sentence that explains it. */
export function Section({ id, title, note, children }: Props) {
  return (
    <Box component="section" aria-labelledby={id}>
      <Typography variant="h2" id={id}>
        {title}
      </Typography>
      {note && (
        <Typography color="textSecondary" sx={{ mt: 0.5, maxWidth: '65ch' }}>
          {note}
        </Typography>
      )}
      <Box sx={{ mt: 1.5 }}>{children}</Box>
    </Box>
  )
}
