import { useEffect, useState } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import LinearProgress from '@mui/material/LinearProgress'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { ApiError } from '../api/http'
import { recordId } from '../api/recordId'
import { NotFoundMessage } from '../components/NotFoundMessage'
import { ResultPage } from '../components/ResultPage'
import { RetryAlert } from '../components/RetryAlert'
import { formatMoney } from '../format/money'
import { policyQuery, refreshPolicies } from '../policies/policies'
import { PolicyNextStep } from '../policies/PolicyNextStep'
import { useUser } from '../session/UserContext'
import { cardText, latestFailure, paymentQuery, type PaymentCheck } from './payments'

const ASK_EVERY_MS = 3_000
const KEEP_ASKING_MS = 60_000

/**
 * Stripe sends people back here, whether they paid or not. Only the server knows, after asking Stripe.
 * A broker can open the page as well, and only sees how the payment stands.
 */
export function AfterPaymentPage() {
  const id = recordId(useParams().id)
  return id === null ? <NotFoundPageContent /> : <PaymentResult key={id} paymentId={id} />
}

function PaymentResult({ paymentId }: { paymentId: number }) {
  const client = useQueryClient()
  const isBroker = useUser().role === 'BROKER'
  const [tookTooLong, setTookTooLong] = useState(false)
  // Not finished, and the customer cannot do anything about it: Stripe has closed its page and has not told us.
  // A broker never gets the address of the page, so for them its absence means nothing.
  const isConfirming = ({ status, url }: PaymentCheck) => !isBroker && status === 'PENDING' && !url
  const query = useQuery({
    ...paymentQuery(paymentId),
    refetchInterval: ({ state }) => (state.data && isConfirming(state.data) && !tookTooLong ? ASK_EVERY_MS : false),
  })
  const payment = query.data
  const confirming = payment !== undefined && isConfirming(payment)
  const status = payment?.status

  useEffect(() => {
    if (confirming && !tookTooLong) {
      const timer = setTimeout(() => setTookTooLong(true), KEEP_ASKING_MS)
      return () => clearTimeout(timer)
    }
  }, [confirming, tookTooLong])

  useEffect(() => {
    if (status) {
      void refreshPolicies(client)
    }
  }, [client, status])

  if (query.error instanceof ApiError && query.error.status === 404) {
    return <NotFoundPageContent />
  }
  if (!payment) {
    return query.error ? (
      <ResultPage
        title="We could not check the payment"
        more={<RetryAlert error={query.error} onTryAgain={() => void query.refetch()} />}
      >
        {isBroker
          ? 'If the customer paid, nothing is lost.'
          : 'If you paid, nothing is lost and you do not need to pay again.'}
      </ResultPage>
    ) : (
      <ResultPage title="Checking the payment">Asking Stripe about the payment.</ResultPage>
    )
  }
  if (confirming) {
    return tookTooLong ? (
      <StillWaiting
        payment={payment}
        onCheckAgain={() => {
          setTookTooLong(false)
          void query.refetch()
        }}
      />
    ) : (
      <ResultPage title="Waiting for Stripe" more={<Waiting />}>
        Stripe has not confirmed the payment of {formatMoney(payment.amount)} yet. This page checks again every few
        seconds.
      </ResultPage>
    )
  }
  return <FinalResult payment={payment} />
}

function Waiting() {
  return (
    <Box sx={{ width: '100%', maxWidth: 520 }}>
      <LinearProgress aria-hidden="true" sx={{ borderRadius: 1, height: 6 }} />
    </Box>
  )
}

function StillWaiting({ payment, onCheckAgain }: { payment: PaymentCheck; onCheckAgain: () => void }) {
  return (
    <ResultPage
      title="Stripe needs more time"
      more={
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
          <Button variant="contained" onClick={onCheckAgain}>
            Check again
          </Button>
          <Button variant="outlined" component={Link} to={`/policies/${payment.policyId}`}>
            Go to the policy
          </Button>
        </Box>
      }
    >
      The payment of {formatMoney(payment.amount)} is not confirmed yet. You do not need to pay again or keep this
      page open. As soon as Stripe confirms it, the policy{' '}
      {payment.policyStatus === 'AWAITING_PAYMENT' ? 'becomes active' : 'shows it'}. If Stripe refuses it, you see the
      reason on the policy and can try again.
    </ResultPage>
  )
}

function FinalResult({ payment }: { payment: PaymentCheck }) {
  const isBroker = useUser().role === 'BROKER'
  // Declined cards are payments of their own, so the reason is found with the policy.
  const policy = useQuery(policyQuery(payment.policyId))
  const declined = payment.status === 'PENDING' && policy.data ? latestFailure(policy.data.payments) : null
  const next = <PolicyNextStep policyId={payment.policyId} />
  const amount = formatMoney(payment.amount)
  const card = cardText(payment)

  switch (payment.status) {
    case 'SUCCEEDED':
      return (
        <ResultPage title="Payment received" more={next}>
          {amount} was paid{card && ` with ${card}`}. Stripe confirmed it.
        </ResultPage>
      )
    case 'PENDING':
      if (isBroker) {
        return (
          <ResultPage title="The customer has not finished paying" more={next}>
            They have started a payment of {amount}. Nothing was charged so far.
          </ResultPage>
        )
      }
      return declined ? (
        <ResultPage title="The payment did not go through" more={next}>
          {declined} Nothing was charged. Try again, or use another card.
        </ResultPage>
      ) : (
        <ResultPage title="The payment is not complete" more={next}>
          You came back before paying. Nothing was charged.
        </ResultPage>
      )
    case 'FAILED':
      return (
        <ResultPage title="The payment did not go through" more={next}>
          {payment.reason ?? 'Stripe did not accept it.'} Nothing was charged.
        </ResultPage>
      )
    case 'CLOSED':
      return (
        <ResultPage title="This payment was closed" more={next}>
          {payment.reason ?? `The payment page for ${amount} was closed before anything was paid.`}
        </ResultPage>
      )
  }
}

function NotFoundPageContent() {
  return (
    <ResultPage title="Payment not found" more={<NotFoundMessage />}>
      {null}
    </ResultPage>
  )
}
