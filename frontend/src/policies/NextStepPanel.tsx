import { useState, type ReactNode, type Ref } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { FocusedAlert } from '../components/FocusedAlert'
import { DocumentDialog } from '../documents/DocumentDialog'
import { SignButton } from '../documents/SignButton'
import { formatMoney, isZero } from '../format/money'
import { latestFailure } from '../payments/payments'
import { PayButton } from '../payments/PayButton'
import { useUser } from '../session/UserContext'
import { amountStyle, colors } from '../theme'
import { nextStep, type NextStep } from './nextStep'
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
  const canPay = step.action?.type === 'pay' || step.action?.type === 'continue-paying'
  const amount = mainAmount(policy, step)
  const lastFailure = explainFailure ? latestFailure(policy.payments) : null
  const inForce = ['AWAITING_SIGNATURE', 'AWAITING_PAYMENT', 'ACTIVE'].includes(policy.status)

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
      {inForce && (
        <Box sx={{ mb: { xs: 3, md: 4 } }}>
          <PolicyTrace status={policy.status} startsLater={startsLater(policy)} />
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
          </Box>
          {alreadySigned && canPay && (
            <FocusedAlert severity="success">You already signed this. Next, pay for your policy.</FocusedAlert>
          )}
          {step.action && (
            <Action
              action={step.action}
              policy={policy}
              lastFailure={lastFailure}
              onAlreadySigned={() => setAlreadySigned(true)}
            />
          )}
          {children}
        </Box>
        {amount && <BigAmount {...amount} />}
      </Box>
    </Box>
  )
}

/** The one amount that matters most right now. Before signing, that is what the customer is about to agree to. */
function mainAmount({ status, account, annualTotal }: Policy, { yourTurn }: NextStep) {
  if (!isZero(account.amountDue)) {
    return { label: 'Amount due', amount: account.amountDue }
  }
  if (!isZero(account.inProgress)) {
    return { label: yourTurn ? 'Not paid yet' : 'Payment in progress', amount: account.inProgress }
  }
  return status === 'AWAITING_SIGNATURE' ? { label: 'Total per year', amount: annualTotal } : null
}

function BigAmount({ label, amount }: { label: string; amount: string }) {
  return (
    <Box sx={{ textAlign: { md: 'right' } }}>
      <Typography sx={{ fontWeight: 600 }}>{label}</Typography>
      <Typography
        sx={{
          ...amountStyle,
          fontSize: { xs: '2.5rem', md: '3rem' },
          fontWeight: 700,
          lineHeight: 1.1,
          letterSpacing: '-0.03em',
        }}
      >
        {formatMoney(amount)}
      </Typography>
    </Box>
  )
}

type ActionProps = {
  action: NonNullable<NextStep['action']>
  policy: Policy
  lastFailure: string | null
  onAlreadySigned: () => void
}

function Action({ action, policy, lastFailure, onAlreadySigned }: ActionProps) {
  const [reading, setReading] = useState(false)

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
