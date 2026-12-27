import Typography from '@mui/material/Typography'
import { AmountTable } from '../components/AmountTable'
import { Section } from '../components/Section'
import { formatTime } from '../format/dates'
import { DemoTag } from './DemoTag'
import { cardText, inOrder, paymentStatusWords, type Payment } from './payments'

/** Every try to pay, also the ones that failed. */
export function PaymentsSection({ payments }: { payments: Payment[] }) {
  return (
    <Section id="payments" title="Payments">
      {payments.length === 0 ? (
        <Typography>No payments yet.</Typography>
      ) : (
        <AmountTable
          labelledBy="payments"
          headings={['Payment', 'Amount']}
          lines={inOrder(payments).map((payment) => ({
            key: payment.id,
            label: <strong>{paymentStatusWords[payment.status]}</strong>,
            details: <PaymentDetails payment={payment} />,
            amount: payment.amount,
            topic: { subject: { kind: 'PAYMENT', id: payment.id }, title: 'Payment' },
          }))}
        />
      )}
    </Section>
  )
}

function PaymentDetails({ payment }: { payment: Payment }) {
  const card = cardText(payment)
  return (
    <>
      {payment.completedAt ? formatTime(payment.completedAt) : `Started ${formatTime(payment.createdAt)}`}
      {card && <div>{card}</div>}
      {payment.reason && <div>{payment.reason}</div>}
      {payment.status === 'PENDING' && <div>Not complete yet.</div>}
      {payment.demo && <DemoTag kind="payment" />}
    </>
  )
}
