import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { useQueryClient } from '@tanstack/react-query'
import { ActionAlert } from '../components/ActionAlert'
import { useLeaving } from '../policies/useLeaving'
import { SIGNATURE_CHECK, startSigning } from './documents'

type Props = {
  documentId: number
  /** DocuSign already has the signature. This button is about to go, so the page has to say it. */
  onAlreadySigned: () => void
}

/** Takes the policyholder to DocuSign. Every click asks for a new link, because each works only once. */
export function SignButton({ documentId, onAlreadySigned }: Props) {
  const client = useQueryClient()
  const { leave, isLeaving, error } = useLeaving(
    () => startSigning(documentId),
    () => {
      onAlreadySigned()
      void client.invalidateQueries({ queryKey: [SIGNATURE_CHECK] })
    },
  )
  return (
    <Box sx={{ display: 'grid', gap: 1.5, justifyItems: 'start' }}>
      <ActionAlert error={error} onTryAgain={leave} />
      <Button variant="contained" size="large" loading={isLeaving} onClick={leave}>
        Sign in DocuSign
      </Button>
      <Typography role="status" variant="body2" sx={{ '&:empty': { display: 'none' } }}>
        {isLeaving && 'Opening DocuSign. This can take a few seconds.'}
      </Typography>
    </Box>
  )
}
