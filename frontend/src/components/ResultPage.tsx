import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { PageHeading } from './PageHeading'

type Props = { title: string; children: ReactNode; more?: ReactNode }

/** Where people land when they come back from DocuSign or Stripe: what really happened, then what is next. */
export function ResultPage({ title, children, more }: Props) {
  return (
    <>
      <PageHeading title={title}>{title}</PageHeading>
      {/* Stays in place while the text changes, so a screen reader reads each new result. */}
      <Typography component="div" role="status" sx={{ mt: 1, maxWidth: '62ch', overflowWrap: 'anywhere' }}>
        {children}
      </Typography>
      {more && <Box sx={{ mt: 4, display: 'grid', gap: 3, justifyItems: 'start' }}>{more}</Box>}
    </>
  )
}
