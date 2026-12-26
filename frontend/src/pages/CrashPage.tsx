import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { MessagePage } from '../components/MessagePage'

/** Shown when a page breaks while drawing itself, instead of a blank screen. */
export function CrashPage() {
  return (
    <MessagePage>
      <title>Something went wrong | PolicyTrace</title>
      <Typography variant="h1">Something went wrong</Typography>
      <Typography role="alert">This page could not be shown. Reloading usually fixes it.</Typography>
      <Button variant="contained" onClick={() => window.location.reload()}>
        Reload the page
      </Button>
    </MessagePage>
  )
}
