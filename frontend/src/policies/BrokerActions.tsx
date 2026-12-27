import { useState, type RefObject } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { useQueryClient } from '@tanstack/react-query'
import { useAction } from '../api/useAction'
import { ActionAlert } from '../components/ActionAlert'
import { FocusedAlert } from '../components/FocusedAlert'
import { checkSignature, waitsForSignature, type SignatureStatus } from '../documents/documents'
import { policyQuery, refreshAfterError, type Policy } from './policies'
import { ReasonDialog } from './ReasonDialog'

type Decision = {
  type: 'paper-signature' | 'withdraw'
  /** What the broker was looking at when they decided, not a newer version that arrives meanwhile. */
  version: number
  path: string
  openedBy: HTMLElement
}

type Props = {
  policy: Policy
  /** Gets the focus when a change removes the button that was pressed. */
  focusAfterChange: RefObject<HTMLElement | null>
}

/** What a broker can do before a policy is active. */
export function BrokerActions({ policy, focusAfterChange }: Props) {
  const [decision, setDecision] = useState<Decision | null>(null)
  const [open, setOpen] = useState(false)
  const toSign = policy.documents.find(waitsForSignature)
  const canWithdraw = policy.status === 'AWAITING_SIGNATURE' || policy.status === 'AWAITING_PAYMENT'
  const customer = policy.customer.businessName

  const refresh = useSignatureRefresh(policy)

  const decide = (type: Decision['type'], path: string, openedBy: HTMLElement) => {
    setDecision({ type, version: policy.version, path, openedBy })
    setOpen(true)
  }

  return (
    <>
      <SignatureAnswer {...refresh} />
      {canWithdraw && (
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
          {toSign && (
            <>
              <Button variant="contained" loading={refresh.isAsking} onClick={refresh.ask}>
                Refresh signature
              </Button>
              <Button
                variant="outlined"
                onClick={(event) =>
                  decide('paper-signature', `/documents/${toSign.id}/paper-signature`, event.currentTarget)
                }
              >
                Record a paper signature
              </Button>
            </>
          )}
          <Button
            variant="outlined"
            onClick={(event) => decide('withdraw', `/policies/${policy.id}/withdraw`, event.currentTarget)}
          >
            Withdraw policy
          </Button>
        </Box>
      )}
      {toSign && (
        <Typography variant="body2" color="textSecondary">
          Refresh signature asks DocuSign if the customer has signed.
        </Typography>
      )}
      {decision?.type === 'paper-signature' && (
        <ReasonDialog
          {...decision}
          open={open}
          onClose={() => setOpen(false)}
          focusAfterChange={focusAfterChange}
          title="Record a paper signature (simulated)"
          confirm="Record signature"
          stillPossible={toSign !== undefined}
        >
          Use this if {customer} signed on paper, or if DocuSign does not work. It counts like a signature in
          DocuSign, so the premium is charged right away. No real paper is checked in this demo.
        </ReasonDialog>
      )}
      {decision?.type === 'withdraw' && (
        <ReasonDialog
          {...decision}
          open={open}
          onClose={() => setOpen(false)}
          focusAfterChange={focusAfterChange}
          title={`Withdraw policy ${policy.number}`}
          confirm="Withdraw policy"
          stillPossible={canWithdraw}
        >
          Withdrawing stops a policy before it becomes active. {customer} can no longer sign or pay, and all
          charges are reversed. This cannot be undone.
        </ReasonDialog>
      )}
    </>
  )
}

/** Not "DocuSign says": when nothing was sent there yet, the server has no reason to ask. */
const SIGNATURE_NOW: Record<SignatureStatus, string> = {
  PENDING: 'The document is not signed yet.',
  SIGNED: 'The document is signed.',
  DECLINED: 'The customer declined to sign.',
  CLOSED: 'This document no longer needs a signature.',
}

/** For a customer who signed but never came back to the app. */
function useSignatureRefresh(policy: Policy) {
  const client = useQueryClient()
  const refresh = useAction({
    mutationFn: checkSignature,
    // Busy until the page shows the result.
    onSuccess: () => client.invalidateQueries(policyQuery(policy.id)),
    onError: (error) => refreshAfterError(client, error),
  })
  const toSign = policy.documents.find(waitsForSignature)
  const asked = policy.documents.find((document) => document.id === refresh.variables)
  const answer = refresh.data?.status
  return {
    ask: () => toSign && refresh.start(toSign.id),
    isAsking: refresh.isPending,
    error: toSign ? refresh.error : null,
    // Later changes on this page can make the answer outdated.
    answer: asked?.signature?.status === answer ? answer : undefined,
  }
}

function SignatureAnswer({ ask, error, answer }: ReturnType<typeof useSignatureRefresh>) {
  if (answer) {
    return <FocusedAlert severity={answer === 'SIGNED' ? 'success' : 'info'}>{SIGNATURE_NOW[answer]}</FocusedAlert>
  }
  return <ActionAlert error={error} onTryAgain={ask} />
}
