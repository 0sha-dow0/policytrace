import type { ReactNode } from 'react'
import Alert from '@mui/material/Alert'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Container from '@mui/material/Container'
import { ServerAsleepError } from '../api/http'
import { useIsWaking, useLogOut, useSessionQuery } from '../session/session'
import { DemoNote } from './DemoNote'
import { errorMessage } from './errorMessage'
import { Logo } from './Logo'
import { Notices } from './Notices'
import { RetryAlert } from './RetryAlert'
import { WakingMessage } from './WakingMessage'

export function SignedInLayout({ children }: { children: ReactNode }) {
  const session = useSessionQuery()
  const logOut = useLogOut()
  const serverSlept = logOut.error instanceof ServerAsleepError
  const wakingServer = useIsWaking(logOut)

  return (
    <Box sx={{ minHeight: '100dvh', display: 'flex', flexDirection: 'column' }}>
      <Box component="header" sx={{ borderBottom: 1, borderColor: 'divider' }}>
        <Container
          sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 2, py: 1.5 }}
        >
          <Logo />
          <Button variant="outlined" loading={logOut.isPending} onClick={() => logOut.mutate()}>
            Log out
          </Button>
        </Container>
      </Box>
      <Container component="main" sx={{ flexGrow: 1, py: { xs: 4, md: 6 } }}>
        <Notices>
          <WakingMessage waiting={logOut.isPending || session.isFetching} knownAsleep={wakingServer} />
          {logOut.isError && !serverSlept && <Alert severity="error">{errorMessage(logOut.error)}</Alert>}
          {serverSlept && !wakingServer && session.isSuccess && (
            <Alert severity="warning">You are still logged in. Please log out again.</Alert>
          )}
          {session.isError && !session.isFetching && (
            <RetryAlert error={session.error} onTryAgain={() => void session.refetch()} />
          )}
        </Notices>
        {children}
      </Container>
      <Container component="footer" sx={{ py: 3 }}>
        <DemoNote />
      </Container>
    </Box>
  )
}
