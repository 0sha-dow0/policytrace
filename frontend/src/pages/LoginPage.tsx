import { useEffect, useRef, type FormEvent } from 'react'
import Alert from '@mui/material/Alert'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { Navigate, useLocation } from 'react-router'
import { ApiError, ServerAsleepError } from '../api/http'
import { DemoNote } from '../components/DemoNote'
import { errorMessage } from '../components/errorMessage'
import { Logo } from '../components/Logo'
import { Notices } from '../components/Notices'
import { TextInput } from '../components/TextInput'
import { TraceArtwork } from '../components/TraceArtwork'
import { WakingMessage } from '../components/WakingMessage'
import { returnPath } from '../session/returnPath'
import { useLogIn, useSessionQuery } from '../session/session'
import { colors } from '../theme'

// The logo, form and footer share one left edge.
const gutter = { xs: 2.5, sm: 6, md: 8, lg: 12 }

export function LoginPage() {
  const location = useLocation()
  const session = useSessionQuery()

  if (session.data?.user) {
    return <Navigate to={returnPath(location.state)} replace />
  }
  return (
    <Box sx={{ minHeight: '100dvh', display: 'grid', gridTemplateColumns: { md: '1fr 1fr' } }}>
      <title>Log in | PolicyTrace</title>
      <Box sx={{ display: 'flex', flexDirection: 'column' }}>
        <Box
          component="header"
          sx={{ px: gutter, py: { xs: 2, md: 4 }, bgcolor: { xs: colors.cerulean, md: 'transparent' } }}
        >
          <Logo />
        </Box>
        <Box
          component="main"
          sx={{ flexGrow: 1, display: 'grid', alignContent: { md: 'center' }, px: gutter, py: 5 }}
        >
          <Box sx={{ width: '100%', maxWidth: 400 }}>
            <Typography variant="h1">Log in</Typography>
            <Typography color="textSecondary" sx={{ mt: 1, mb: 4 }}>
              General liability policies for brokers and the businesses they insure.
            </Typography>
            <LoginForm />
          </Box>
        </Box>
        <Box component="footer" sx={{ px: gutter, py: 3 }}>
          <DemoNote />
        </Box>
      </Box>
      <Box
        sx={{ display: { xs: 'none', md: 'grid' }, placeItems: 'center', p: 8, bgcolor: colors.cerulean }}
      >
        <TraceArtwork />
      </Box>
    </Box>
  )
}

function LoginForm() {
  const session = useSessionQuery()
  const logIn = useLogIn()
  const email = useRef<HTMLInputElement>(null)
  const password = useRef<HTMLInputElement>(null)
  const submit = useRef<HTMLButtonElement>(null)

  const wakingServer = logIn.error instanceof ServerAsleepError && session.isFetching
  const busy = logIn.isPending || wakingServer
  const fields = logIn.error instanceof ApiError ? logIn.error.fields : {}

  useEffect(() => {
    if (busy || !logIn.error) {
      return
    }
    // The button was disabled while busy, which drops the focus. Put it where the person continues.
    if (fields.email) {
      email.current?.focus()
    } else if (fields.password || (logIn.error instanceof ApiError && logIn.error.code === 'BAD_CREDENTIALS')) {
      password.current?.focus()
      password.current?.select()
    } else {
      submit.current?.focus()
    }
  }, [busy, logIn.error, fields.email, fields.password])

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!busy) {
      logIn.mutate({ email: email.current?.value ?? '', password: password.current?.value ?? '' })
    }
  }

  return (
    <Box component="form" noValidate onSubmit={handleSubmit} aria-label="Log in">
      <Notices>
        <WakingMessage waiting={busy || session.isFetching} knownAsleep={wakingServer} />
        {!busy && <LoginNotice error={logIn.error} />}
      </Notices>
      <Box sx={{ display: 'grid', gap: 3 }}>
        <TextInput
          label="Email"
          name="email"
          error={fields.email}
          inputRef={email}
          inputProps={{
            type: 'email',
            autoComplete: 'username',
            autoCapitalize: 'none',
            spellCheck: false,
            autoFocus: true,
            readOnly: busy,
          }}
        />
        <TextInput
          label="Password"
          name="password"
          error={fields.password}
          inputRef={password}
          inputProps={{ type: 'password', autoComplete: 'current-password', readOnly: busy }}
        />
        <Button type="submit" variant="contained" size="large" ref={submit} loading={busy}>
          Log in
        </Button>
      </Box>
    </Box>
  )
}

/** One notice at a time: what the server said, whether it woke up, or how the last session ended. */
function LoginNotice({ error }: { error: Error | null }) {
  const session = useSessionQuery()
  const serverSlept = error instanceof ServerAsleepError

  if (error && !serverSlept) {
    return <Alert severity="error">{errorMessage(error)}</Alert>
  }
  if (session.isError && !session.isFetching) {
    return (
      <Alert
        severity="error"
        action={
          <Button color="inherit" onClick={() => void session.refetch()}>
            Try again
          </Button>
        }
      >
        {errorMessage(session.error)}
      </Alert>
    )
  }
  if (serverSlept) {
    return <Alert severity="info">The server is ready. Please log in again.</Alert>
  }
  if (session.data?.user === null && session.data.ended === 'expired') {
    return <Alert severity="info">Your session ended. Please log in again.</Alert>
  }
  if (session.data?.user === null && session.data.ended === 'logged-out') {
    return <Alert severity="success">You are logged out.</Alert>
  }
  return null
}
