import Button from '@mui/material/Button'
import { ApiError, ServerAsleepError } from '../api/http'
import { errorMessage } from './errorMessage'
import { FocusedAlert } from './FocusedAlert'

type Props = {
  error: Error | null
  onTryAgain: () => void
  /** For the answer that someone else changed the policy in the meantime. */
  onReload?: () => void
  /** Actions with a key can say that repeating them is safe. */
  neverTwice?: boolean
  /** Inputs that show their own error. If they say it all, there is no second message here. */
  fields?: string[]
}

/** Why a button did not work, and what to do next. */
export function ActionAlert({ error, onTryAgain, onReload, neverTwice = false, fields = [] }: Props) {
  if (!error || (error instanceof ApiError && saidByFields(error, fields))) {
    return null
  }
  const changed = error instanceof ApiError && error.code === 'POLICY_CHANGED'
  // A 502 with a body from the API: Stripe or DocuSign did not answer, and nothing was changed.
  const worthRepeating = error instanceof ServerAsleepError || (error instanceof ApiError && error.status >= 500)

  return (
    <FocusedAlert
      severity="error"
      action={
        changed && onReload ? (
          <Button color="inherit" onClick={onReload}>
            Reload
          </Button>
        ) : worthRepeating ? (
          <Button color="inherit" onClick={onTryAgain}>
            Try again
          </Button>
        ) : undefined
      }
    >
      {error instanceof ServerAsleepError ? noAnswer(neverTwice) : errorMessage(error)}
    </FocusedAlert>
  )
}

function saidByFields(error: ApiError, fields: string[]): boolean {
  const wrong = Object.keys(error.fields)
  return wrong.length > 0 && wrong.every((name) => fields.includes(name))
}

function noAnswer(neverTwice: boolean): string {
  return neverTwice
    ? 'The server did not answer, so we do not know if this went through. Please try again. It will not happen twice.'
    : 'The server did not answer. Please try again.'
}
