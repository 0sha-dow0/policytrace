import { useId, useRef, useState } from 'react'
import Button from '@mui/material/Button'
import Dialog from '@mui/material/Dialog'
import DialogActions from '@mui/material/DialogActions'
import DialogContent from '@mui/material/DialogContent'
import DialogTitle from '@mui/material/DialogTitle'
import Typography from '@mui/material/Typography'
import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { apiPost } from '../api/http'
import { useAction } from '../api/useAction'
import { ActionAlert } from '../components/ActionAlert'
import { policyListQuery } from '../policies/policies'

type Props = { onStart: () => void; onDone: () => void }

/** Puts the demo customers back as they were. Everything that people added goes away, so it asks first. */
export function ResetDemo({ onStart, onDone }: Props) {
  const client = useQueryClient()
  const titleId = useId()
  const button = useRef<HTMLButtonElement>(null)
  const [open, setOpen] = useState(false)
  const reset = useAction({
    mutationFn: () => apiPost<void>('/demo/reset'),
    onSuccess: async () => {
      await showFreshList(client)
      setOpen(false)
      onDone()
    },
  })
  const start = () => {
    onStart()
    reset.start()
  }
  const close = () => {
    if (!reset.isPending) {
      setOpen(false)
    }
  }

  return (
    <>
      <Button ref={button} variant="outlined" onClick={() => setOpen(true)}>
        Reset demo data
      </Button>
      <Dialog
        open={open}
        onClose={close}
        disableRestoreFocus
        fullWidth
        maxWidth="sm"
        aria-labelledby={titleId}
        slotProps={{
          transition: {
            onExited: () => {
              reset.reset()
              button.current?.focus()
            },
          },
        }}
      >
        <DialogTitle id={titleId}>Reset demo data</DialogTitle>
        <DialogContent sx={{ display: 'grid', gap: 2 }}>
          <Typography>
            This deletes all policies, customers and their logins, payments, refunds, documents, history and the
            integration log. <strong>Everything that people added is deleted too.</strong> This cannot be undone.
          </Typography>
          <Typography>
            Then the six demo customers are made again. Your own login stays. Customers who are logged in are logged
            out.
          </Typography>
          <Typography role="status" sx={{ '&:empty': { display: 'none' } }}>
            {reset.isPending && 'Resetting. This can take up to a minute, because every payment is made again at Stripe.'}
          </Typography>
          <ActionAlert error={reset.error} onTryAgain={start} />
        </DialogContent>
        <DialogActions sx={{ px: 3, py: 2 }}>
          <Button onClick={close} disabled={reset.isPending}>
            Cancel
          </Button>
          <Button variant="contained" loading={reset.isPending} onClick={start}>
            Delete and reset
          </Button>
        </DialogActions>
      </Dialog>
    </>
  )
}

/** Nothing that was loaded before the reset is true any more. */
async function showFreshList(client: QueryClient): Promise<void> {
  client.removeQueries({ type: 'inactive' })
  await client.invalidateQueries(policyListQuery)
}
