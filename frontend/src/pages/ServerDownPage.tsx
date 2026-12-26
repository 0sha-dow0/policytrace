import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { errorMessage } from '../components/errorMessage'
import { MessagePage } from '../components/MessagePage'

export function ServerDownPage({ error, onTryAgain }: { error: Error; onTryAgain: () => void }) {
  return (
    <MessagePage>
      <title>Not available | PolicyTrace</title>
      <Typography variant="h1">PolicyTrace is not available</Typography>
      <Typography role="alert">{errorMessage(error)}</Typography>
      <Button variant="contained" onClick={onTryAgain}>
        Try again
      </Button>
    </MessagePage>
  )
}
