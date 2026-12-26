import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { ActionAlert } from '../components/ActionAlert'
import { useLeaving } from '../policies/useLeaving'
import { startSigning } from './documents'

type Props = { documentId: number; label?: string }

/** Takes the policyholder to DocuSign. Every click asks for a new link, because each works only once. */
export function SignButton({ documentId, label = 'Sign in DocuSign' }: Props) {
  const { leave, isLeaving, error } = useLeaving(() => startSigning(documentId))
  return (
    <Box sx={{ display: 'grid', gap: 1.5, justifyItems: 'start' }}>
      <ActionAlert error={error} onTryAgain={leave} />
      <Button variant="contained" size="large" loading={isLeaving} onClick={leave}>
        {label}
      </Button>
      <Typography role="status" variant="body2" sx={{ '&:empty': { display: 'none' } }}>
        {isLeaving && 'Opening DocuSign. This can take a few seconds.'}
      </Typography>
    </Box>
  )
}
