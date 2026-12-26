import Alert from '@mui/material/Alert'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { ActionAlert } from '../components/ActionAlert'
import { useLeaving } from '../policies/useLeaving'
import { startPayment } from './payments'

type Props = {
  policyId: number
  label: string
  /** Why the try before this one did not work. */
  lastFailure: string | null
}

/** Takes the policyholder to Stripe. While a payment page is still open, the server gives the same one. */
export function PayButton({ policyId, label, lastFailure }: Props) {
  const { leave, isLeaving, error } = useLeaving(() => startPayment(policyId))
  return (
    <Box sx={{ display: 'grid', gap: 1.5, justifyItems: 'start' }}>
      {error ? (
        <ActionAlert error={error} onTryAgain={leave} neverTwice />
      ) : (
        lastFailure && <Alert severity="warning">Your last try did not go through. {lastFailure}</Alert>
      )}
      <Button variant="contained" size="large" loading={isLeaving} onClick={leave}>
        {label}
      </Button>
      <Typography role="status" variant="body2" sx={{ '&:empty': { display: 'none' } }}>
        {isLeaving && 'Opening Stripe. This can take a few seconds.'}
      </Typography>
      <TestCardHint />
    </Box>
  )
}

function TestCardHint() {
  return (
    <Typography variant="body2" color="textSecondary">
      This is a test payment. Use card <CardNumber>4242 4242 4242 4242</CardNumber>. To see a declined card, use{' '}
      <CardNumber>4000 0000 0000 0002</CardNumber>.
    </Typography>
  )
}

function CardNumber({ children }: { children: string }) {
  return <span style={{ whiteSpace: 'nowrap' }}>{children}</span>
}
