import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Container from '@mui/material/Container'
import { Logo } from './Logo'

/** A page with one message, for moments when there is nothing else to show. */
export function MessagePage({ children }: { children: ReactNode }) {
  return (
    <Container sx={{ py: { xs: 3, md: 4 } }}>
      <header>
        <Logo />
      </header>
      <Box component="main" sx={{ mt: { xs: 8, md: 14 }, maxWidth: 520, display: 'grid', gap: 2, justifyItems: 'start' }}>
        {children}
      </Box>
    </Container>
  )
}
