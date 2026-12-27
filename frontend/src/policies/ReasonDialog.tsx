import { useId, useRef, type FormEvent, type ReactNode, type RefObject } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Dialog from '@mui/material/Dialog'
import DialogActions from '@mui/material/DialogActions'
import DialogContent from '@mui/material/DialogContent'
import DialogTitle from '@mui/material/DialogTitle'
import Typography from '@mui/material/Typography'
import { useQueryClient } from '@tanstack/react-query'
import { postOnceOnly } from '../api/actionKeys'
import { useAction } from '../api/useAction'
import { ActionAlert } from '../components/ActionAlert'
import { fieldErrors } from '../components/fieldErrors'
import { TextInput } from '../components/TextInput'
import { refreshAfterError, refreshPolicies, showChangedPolicy, type Policy } from './policies'

type Props = {
  open: boolean
  onClose: () => void
  /** Where the action is sent, with the version of the policy the broker was looking at. */
  path: string
  version: number
  title: string
  children: ReactNode
  confirm: string
  /** False once the policy has moved on, for example because the customer has just paid. */
  stillPossible: boolean
  /** The button that opened this. It gets the focus back, unless the change removed it. */
  openedBy: HTMLElement
  focusAfterChange: RefObject<HTMLElement | null>
}

/** Asks for a reason before a change that cannot be undone. The answer is the changed policy. */
export function ReasonDialog(props: Props) {
  const { open, onClose, path, version, title, children, confirm, stillPossible, openedBy, focusAfterChange } = props
  const client = useQueryClient()
  const titleId = useId()
  const formId = useId()
  const input = useRef<HTMLInputElement>(null)
  const change = useAction({
    mutationFn: (reason: string) => postOnceOnly<Policy>(path, { version, reason }),
    onSuccess: async (policy) => {
      await showChangedPolicy(client, policy)
      onClose()
    },
    onError: (error) => {
      refreshAfterError(client, error)
      if (fieldErrors(error).reason) {
        input.current?.focus()
      }
    },
  })

  const send = () => change.start(input.current?.value ?? '')
  const close = () => {
    if (!change.isPending) {
      onClose()
    }
  }
  const afterClosing = () => {
    change.reset()
    // The dialog has let go of the focus and the page is readable again, so this is the only move.
    const target = openedBy.isConnected ? openedBy : focusAfterChange.current
    target?.focus()
  }

  return (
    <Dialog
      open={open}
      onClose={close}
      disableRestoreFocus
      fullWidth
      maxWidth="sm"
      aria-labelledby={titleId}
      slotProps={{ transition: { onExited: afterClosing } }}
    >
      <DialogTitle id={titleId}>{title}</DialogTitle>
      <DialogContent sx={{ display: 'grid', gap: 2.5 }}>
        <Typography>{children}</Typography>
        <Box
          component="form"
          id={formId}
          noValidate
          onSubmit={(event: FormEvent<HTMLFormElement>) => {
            event.preventDefault()
            send()
          }}
        >
          <TextInput
            label="Reason"
            name="reason"
            hint="One sentence. It is kept with the policy."
            error={fieldErrors(change.error).reason}
            multiline
            inputRef={input}
            inputProps={{ autoFocus: true, readOnly: change.isPending }}
          />
        </Box>
        <ActionAlert
          error={change.error}
          neverTwice
          fields={['reason']}
          onTryAgain={send}
          onReload={() => {
            void refreshPolicies(client)
            onClose()
          }}
        />
      </DialogContent>
      <DialogActions sx={{ px: 3, pb: 3, pt: 1 }}>
        <Button onClick={close} disabled={change.isPending}>
          {stillPossible ? 'Cancel' : 'Close'}
        </Button>
        {stillPossible && (
          <Button type="submit" form={formId} variant="contained" loading={change.isPending}>
            {confirm}
          </Button>
        )}
      </DialogActions>
    </Dialog>
  )
}
