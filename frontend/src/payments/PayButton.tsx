import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { ActionAlert } from '../components/ActionAlert'
import { useLeaving } from '../policies/useLeaving'
import { startPayment } from './payments'

type Props = { policyId: number; label: string }

/** Takes the policyholder to Stripe. While a payment page is still open, the server gives the same one. */
export function PayButton({ policyId, label }: Props) {
  const { leave, isLeaving, error } = useLeaving(() => startPayment(policyId))
  return (
    <Box sx={{ display: 'grid', gap: 1.5, justifyItems: 'start' }}>
      <ActionAlert error={error} onTryAgain={leave} neverTwice />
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

export function TestCardHint() {
  return (
    <Typography variant="body2" color="textSecondary">
      This is a test payment. Use card <Box component="span" sx={{ whiteSpace: 'nowrap' }}>4242 4242 4242 4242</Box>.
      Any future date and any 3-digit code work.
    </Typography>
  )
}
