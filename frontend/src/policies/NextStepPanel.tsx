import { useState, type ReactNode, type Ref } from 'react'
import Alert from '@mui/material/Alert'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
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
  const step = nextStep(policy, role)
  const { amountDue, inProgress } = policy.account
  const canPay = step.action?.type === 'pay' || step.action?.type === 'continue-paying'
  const failure = explainFailure && canPay ? latestFailure(policy.payments) : null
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
          {failure && <Alert severity="warning">Your last try did not go through. {failure}</Alert>}
          {step.action && <Action action={step.action} policy={policy} />}
          {children}
        </Box>
        {!isZero(amountDue) && <BigAmount label="Amount due" amount={amountDue} />}
        {isZero(amountDue) && !isZero(inProgress) && (
          <BigAmount label={step.yourTurn ? 'Not paid yet' : 'Payment in progress'} amount={inProgress} />
        )}
      </Box>
    </Box>
  )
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

function Action({ action, policy }: { action: NonNullable<NextStep['action']>; policy: Policy }) {
  const [reading, setReading] = useState(false)

  if (action.type === 'pay') {
    return <PayButton policyId={policy.id} label={`Pay ${formatMoney(policy.account.amountDue)}`} />
  }
  if (action.type === 'continue-paying') {
    return <PayButton policyId={policy.id} label="Continue paying" />
  }
  return (
    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5, alignItems: 'start' }}>
      <SignButton documentId={action.documentId} />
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
