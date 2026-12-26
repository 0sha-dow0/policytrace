import Alert from '@mui/material/Alert'
import Button from '@mui/material/Button'
import { errorMessage } from './errorMessage'

export function RetryAlert({ error, onTryAgain }: { error: Error; onTryAgain: () => void }) {
  return (
    <Alert
      severity="error"
      action={
        <Button color="inherit" onClick={onTryAgain}>
          Try again
        </Button>
      }
    >
      {errorMessage(error)}
    </Alert>
  )
}
