import { useId, useLayoutEffect, useRef, useState, type FormEvent, type ReactNode, type RefObject } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Dialog from '@mui/material/Dialog'
import DialogActions from '@mui/material/DialogActions'
import DialogContent from '@mui/material/DialogContent'
import DialogTitle from '@mui/material/DialogTitle'
import Typography from '@mui/material/Typography'
import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { postOnceOnly } from '../api/actionKeys'
import { useAction } from '../api/useAction'
import { ActionAlert } from '../components/ActionAlert'
import { fieldErrors } from '../components/fieldErrors'
import { TextInput } from '../components/TextInput'
import { refreshAfterError, refreshPolicies, showChangedPolicy, type Policy } from '../policies/policies'
import { colors } from '../theme'

/** What every dialog gets from the button that opens it. */
export type DialogControls = {
  open: boolean
  onClose: () => void
  /** What the broker was looking at when they decided, not a newer version that arrives meanwhile. */
  policy: Policy
  /** False once the policy has moved on, for example because the customer has just paid. */
  stillPossible: boolean
  /** The button that opened this. It gets the focus back, unless the change removed it. */
  openedBy: HTMLElement
  focusAfterChange: RefObject<HTMLElement | null>
}

type ButtonProps = {
  label: ReactNode
  policy: Policy
  /** False hides the button, but lets an open dialog finish. */
  possible: boolean
  /** Gets the focus when a change removes the button that was pressed. */
  focusAfterChange: RefObject<HTMLElement | null>
  dialog: (controls: DialogControls) => ReactNode
}

/** A button for one change by the broker. Each time it is pressed, its form starts fresh. */
export function ChangeButton({ label, policy, possible, focusAfterChange, dialog }: ButtonProps) {
  const [opened, setOpened] = useState<{ policy: Policy; by: HTMLElement; times: number } | null>(null)
  const [open, setOpen] = useState(false)
  return (
    <>
      {possible && (
        <Button
          variant="outlined"
          onClick={(event) => {
            setOpened({ policy, by: event.currentTarget, times: (opened?.times ?? 0) + 1 })
            setOpen(true)
          }}
        >
          {label}
        </Button>
      )}
      {opened && (
        <FreshForm key={opened.times}>
          {dialog({
            open,
            onClose: () => setOpen(false),
            policy: opened.policy,
            stillPossible: possible,
            openedBy: opened.by,
            focusAfterChange,
          })}
        </FreshForm>
      )}
    </>
  )
}

function FreshForm({ children }: { children: ReactNode }) {
  return children
}

type Props = DialogControls & {
  title: string
  /** What this change means, in one or two sentences. */
  children: ReactNode
  /** The inputs of this change. They show what the server says about them. */
  inputs?: (errors: Record<string, string>) => ReactNode
  /** Old, new and difference, worked out by the server. */
  preview?: ReactNode
  /** Where the change is sent, and what is sent besides the reason. */
  path: string
  body: object
  /** Off while there is nothing to confirm yet. */
  ready?: boolean
  withReason?: boolean
  reasonHint?: string
  confirm: string
  dismiss?: string
  /** For answers that are not the changed policy page. */
  onChanged?: (client: QueryClient) => Promise<void>
}

/** The one form for every change by the broker: inputs, what changes, a reason, and one button to confirm. */
export function ChangeDialog(props: Props) {
  const { open, onClose, stillPossible, openedBy, focusAfterChange, title, children, inputs, preview } = props
  const { path, body, ready = true, withReason = true, reasonHint, confirm, dismiss = 'Cancel', onChanged } = props
  const client = useQueryClient()
  const titleId = useId()
  const formId = useId()
  const form = useRef<HTMLFormElement>(null)
  const reason = useRef<HTMLInputElement>(null)
  const change = useAction({
    mutationFn: ({ body, reason }: { body: object; reason?: string }) =>
      postOnceOnly<unknown>(path, { ...body, reason }),
    onSuccess: async (answer) => {
      await (onChanged ? onChanged(client) : showChangedPolicy(client, answer as Policy))
      onClose()
    },
    onError: (error) => refreshAfterError(client, error),
  })
  // What the server said about the inputs on screen. An answer about earlier inputs no longer counts.
  const error = JSON.stringify(change.variables?.body) === JSON.stringify(body) ? change.error : null
  const errors = fieldErrors(error)

  useLayoutEffect(() => {
    form.current?.querySelector<HTMLElement>('[aria-invalid=true]')?.focus()
  }, [change.error])

  const send = () => {
    if (ready) {
      change.start({ body, reason: withReason ? (reason.current?.value ?? '') : undefined })
    }
  }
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
        <Typography component="div" sx={{ overflowWrap: 'anywhere' }}>
          {children}
        </Typography>
        <Box
          component="form"
          id={formId}
          ref={form}
          noValidate
          onSubmit={(event: FormEvent<HTMLFormElement>) => {
            event.preventDefault()
            send()
          }}
          sx={{ '&:empty': { display: 'none' } }}
        >
          {(inputs || withReason) && (
            <Box
              component="fieldset"
              disabled={change.isPending}
              sx={{ border: 0, m: 0, p: 0, minWidth: 0, display: 'grid', gap: 2.5 }}
            >
              {inputs?.(errors)}
              {preview}
              {withReason && (
                <TextInput
                  label="Reason"
                  name="reason"
                  hint={reasonHint ?? 'One sentence. It is kept with the policy.'}
                  error={errors.reason}
                  multiline
                  inputRef={reason}
                  inputProps={{ autoFocus: !inputs }}
                />
              )}
            </Box>
          )}
        </Box>
        <ActionAlert
          error={error}
          neverTwice
          fields={['reason', ...Object.keys(body)]}
          onTryAgain={send}
          onReload={() => {
            void refreshPolicies(client)
            onClose()
          }}
        />
      </DialogContent>
      <DialogActions sx={{ px: 3, py: 2, borderTop: `1px solid ${colors.line}` }}>
        <Button onClick={close} disabled={change.isPending}>
          {stillPossible ? dismiss : 'Close'}
        </Button>
        {stillPossible && (
          <Button type="submit" form={formId} variant="contained" disabled={!ready} loading={change.isPending}>
            {confirm}
          </Button>
        )}
      </DialogActions>
    </Dialog>
  )
}
