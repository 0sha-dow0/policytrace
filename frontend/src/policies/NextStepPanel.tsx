import { useState, type ReactNode, type Ref } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { Link } from 'react-router'
import { FocusedAlert } from '../components/FocusedAlert'
import { DocumentDialog } from '../documents/DocumentDialog'
import { waitsForSignature } from '../documents/documents'
import { SignButton } from '../documents/SignButton'
import { Amount } from '../explain/Amount'
import type { Topic } from '../explain/explanations'
import { formatMoney, isZero } from '../format/money'
import { latestFailure } from '../payments/payments'
import { PayButton } from '../payments/PayButton'
import { openRefund } from '../refunds/refunds'
import { useUser } from '../session/UserContext'
import { colors } from '../theme'
import { CorrectionSummary, useOpenCorrection } from './CorrectionSummary'
import { cancellationText, isPaying, nextStep, type Action } from './nextStep'
import type { Policy } from './policies'
import { PolicyTrace } from './PolicyTrace'
import { startsLater } from './status'

type Props = {
  policy: Policy
  headingRef?: Ref<HTMLHeadingElement>
  /** Off on pages that already say why the last try did not work. */
  explainFailure?: boolean
  /** What the broker can do here. */
  children?: ReactNode
}

/** The first thing on every policy: where it stands, what is due, and what to do now. */
export function NextStepPanel({ policy, headingRef, explainFailure = true, children }: Props) {
  const { role } = useUser()
  const [alreadySigned, setAlreadySigned] = useState(false)
  const step = nextStep(policy, role)
  const actions = [step.action, step.alsoPay].filter((action) => action !== undefined)
  const canPay = actions.some((action) => action.type === 'pay' || action.type === 'continue-paying')
  const amount = mainAmount(policy)
  const correction = useOpenCorrection(policy, amount?.amount)
  const cancellation = cancellationText(policy, role)
  const lastFailure = explainFailure ? latestFailure(policy.payments) : null
  const inForce = ['AWAITING_SIGNATURE', 'AWAITING_PAYMENT', 'ACTIVE'].includes(policy.status)
  // Later changes to an active policy have steps of their own, so "Paid" would be wrong while something is open.
  const somethingOpen = amount !== null || policy.documents.some(waitsForSignature)
  const showTrace = inForce && !(policy.status === 'ACTIVE' && somethingOpen)

  return (
    <Box
      component="section"
      aria-labelledby="next-step"
      sx={{
        bgcolor: step.yourTurn ? colors.blush : inForce ? colors.mist : colors.quiet,
        borderRadius: 2,
        p: { xs: 2.5, md: 4 },
      }}
    >
      {showTrace && (
        <Box sx={{ mb: { xs: 3, md: 4 } }}>
          <PolicyTrace status={policy.status} startsLater={startsLater(policy)} />
        </Box>
      )}
      {correction && amount && (
        <Box sx={{ mb: 3 }}>
          <CorrectionSummary {...correction}>
            <BigAmount {...amount} />
          </CorrectionSummary>
        </Box>
      )}
      <Box
        sx={{
          display: 'grid',
          gridTemplateColumns: { md: 'minmax(0, 1fr) auto' },
          columnGap: 6,
          rowGap: 3,
          alignItems: 'start',
        }}
      >
        <Box sx={{ order: { xs: 1, md: 0 }, display: 'grid', gap: 2.5, justifyItems: 'start' }}>
          <Box>
            <Typography
              variant="h2"
              id="next-step"
              ref={headingRef}
              tabIndex={-1}
              sx={{ fontSize: '1.5rem', letterSpacing: '-0.015em', outline: 'none' }}
            >
              {step.title}
            </Typography>
            <Typography sx={{ mt: 0.75, maxWidth: '58ch', overflowWrap: 'anywhere' }}>{step.text}</Typography>
            {cancellation && (
              <Typography sx={{ mt: 0.75, maxWidth: '58ch', overflowWrap: 'anywhere' }}>{cancellation}</Typography>
            )}
          </Box>
          {alreadySigned && canPay && (
            <FocusedAlert severity="success">You already signed this. Next, pay for your policy.</FocusedAlert>
          )}
          {actions.map((action) => (
            <ActionButton
              key={action.type}
              action={action}
              policy={policy}
              lastFailure={lastFailure}
              onAlreadySigned={() => setAlreadySigned(true)}
            />
          ))}
          {children}
        </Box>
        {amount && !correction && (
          <Box sx={{ textAlign: { md: 'right' } }}>
            <BigAmount {...amount} />
          </Box>
        )}
      </Box>
    </Box>
  )
}

/** The one amount that matters most right now. Before signing, that is what the customer is about to agree to. */
function mainAmount(policy: Policy): Topic | null {
  const { status, account, annualTotal } = policy
  // While a payment page is open, its amount is what the button on this page is about.
  const due = isPaying(policy) ? account.inProgress : account.amountDue
  if (!isZero(due)) {
    return { subject: { kind: 'OPEN' }, title: 'Amount due', amount: due }
  }
  const refund = openRefund(policy)
  if (refund) {
    return { subject: { kind: 'REFUND', id: refund.id }, title: 'Refund', amount: refund.amount }
  }
  if (!isZero(account.credit)) {
    return { subject: { kind: 'OPEN' }, title: 'Credit', amount: account.credit }
  }
  return status === 'AWAITING_SIGNATURE'
    ? { subject: { kind: 'YEARLY_TOTAL' }, title: 'Total per year', amount: annualTotal }
    : null
}

function BigAmount(topic: Topic) {
  return (
    <Box>
      <Typography sx={{ fontWeight: 600 }}>{topic.title}</Typography>
      <Typography
        sx={{
          fontSize: { xs: '2.5rem', md: '3rem' },
          fontWeight: 700,
          lineHeight: 1.1,
          letterSpacing: '-0.03em',
        }}
      >
        <Amount {...topic} />
      </Typography>
    </Box>
  )
}

type ActionProps = {
  action: Action
  policy: Policy
  lastFailure: string | null
  onAlreadySigned: () => void
}

function ActionButton({ action, policy, lastFailure, onAlreadySigned }: ActionProps) {
  const [reading, setReading] = useState(false)

  if (action.type === 'refund') {
    return (
      <Button component={Link} to={`/refunds/${action.refundId}`} variant="contained" size="large">
        {action.label}
      </Button>
    )
  }
  if (action.type !== 'sign') {
    const label = action.type === 'pay' ? `Pay ${formatMoney(policy.account.amountDue)}` : 'Continue paying'
    return <PayButton policyId={policy.id} label={label} lastFailure={lastFailure} />
  }
  return (
    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5, alignItems: 'start' }}>
      <SignButton documentId={action.documentId} onAlreadySigned={onAlreadySigned} />
      <Button variant="outlined" size="large" onClick={() => setReading(true)}>
        Read the document
      </Button>
      <DocumentDialog
        policyId={policy.id}
        documentId={action.documentId}
        open={reading}
        onClose={() => setReading(false)}
      />
    </Box>
  )
}
