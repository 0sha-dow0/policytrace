import { useRef, type ReactNode } from 'react'
import Alert from '@mui/material/Alert'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Chip from '@mui/material/Chip'
import Container from '@mui/material/Container'
import MuiLink from '@mui/material/Link'
import Typography from '@mui/material/Typography'
import { Link } from 'react-router'
import type { Role } from '../api/auth'
import { ServerAsleepError } from '../api/http'
import { useIsWaking, useLogOut, useSessionQuery } from '../session/session'
import { useUser } from '../session/UserContext'
import { colors, visuallyHidden } from '../theme'
import { DemoNote } from './DemoNote'
import { errorMessage } from './errorMessage'
import { Logo } from './Logo'
import { Notices } from './Notices'
import { RetryAlert } from './RetryAlert'
import { useKeepFocus } from './useKeepFocus'
import { WakingMessage } from './WakingMessage'

const ROLES: Record<Role, { name: string; color: string }> = {
  BROKER: { name: 'Broker', color: colors.cerulean },
  POLICYHOLDER: { name: 'Policyholder', color: colors.pink },
}

export function SignedInLayout({ children }: { children: ReactNode }) {
  const user = useUser()
  const role = ROLES[user.role]
  const session = useSessionQuery()
  const logOut = useLogOut()
  const serverSlept = logOut.error instanceof ServerAsleepError
  const wakingServer = useIsWaking(logOut)
  const page = useRef<HTMLDivElement>(null)
  useKeepFocus(page)

  return (
    <Box ref={page} sx={{ minHeight: '100dvh', display: 'flex', flexDirection: 'column' }}>
      <Box component="header" sx={{ borderBottom: 1, borderColor: 'divider' }}>
        <Container
          sx={{
            display: 'flex',
            // On a laptop everything stays on one line, and a long email address breaks instead.
            flexWrap: { xs: 'wrap', md: 'nowrap' },
            alignItems: 'center',
            columnGap: 2,
            rowGap: 1,
            py: 1.5,
          }}
        >
          <MuiLink component={Link} to="/" underline="none" aria-label="PolicyTrace, start page">
            <Logo />
          </MuiLink>
          {user.role === 'BROKER' && (
            <Box
              component="nav"
              aria-label="Broker pages"
              sx={{ order: { xs: 2, md: 0 }, ml: { md: 1 }, flexShrink: 0, display: 'flex', columnGap: 2 }}
            >
              <MuiLink component={Link} to="/activity" sx={{ py: 0.5 }}>
                Integration log
              </MuiLink>
              <MuiLink component={Link} to="/reconciliation" sx={{ py: 0.5 }}>
                Compare with Stripe
              </MuiLink>
            </Box>
          )}
          <Box
            sx={{
              // On a phone, who is signed in gets a line of its own below the logo and the button.
              order: { xs: 1, md: 0 },
              width: { xs: '100%', md: 'auto' },
              ml: { md: 'auto' },
              display: 'flex',
              alignItems: 'center',
              gap: 1.25,
              minWidth: 0,
            }}
          >
            <Chip size="small" label={role.name} sx={{ bgcolor: role.color, color: colors.ink, fontWeight: 600 }} />
            <Typography variant="body2" color="textSecondary" sx={{ minWidth: 0, overflowWrap: 'anywhere' }}>
              <Box component="span" sx={(theme) => ({ [theme.breakpoints.down('lg')]: visuallyHidden })}>
                Signed in as{' '}
              </Box>
              {user.email}
            </Typography>
          </Box>
          <Button
            variant="outlined"
            loading={logOut.isPending}
            onClick={() => logOut.mutate()}
            sx={{ ml: { xs: 'auto', md: 0 } }}
          >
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
