import MuiLink from '@mui/material/Link'
import { Link } from 'react-router'
import { AmountTable } from '../components/AmountTable'
import { Section } from '../components/Section'
import { Amount } from '../explain/Amount'
import { formatTime } from '../format/dates'
import { DemoTag } from '../payments/DemoTag'
import { cardText } from '../payments/payments'
import { partStatusWords, refundStatusWords, type Refund } from './refunds'

/** Money that goes back to the customer, with every part of it. */
export function RefundsSection({ refunds }: { refunds: Refund[] }) {
  if (refunds.length === 0) {
    return null
  }
  return (
    <Section id="refunds" title="Refunds">
      <AmountTable
        labelledBy="refunds"
        headings={['Refund', 'Amount']}
        lines={refunds.map((refund) => ({
          key: refund.id,
          topic: refundTopic(refund),
          label: <strong>{refundStatusWords[refund.status]}</strong>,
          details: (
            <>
              {refund.completedAt ? formatTime(refund.completedAt) : `Started ${formatTime(refund.createdAt)}`}
              {refund.status === 'CLOSED' && <div>The amount changed before it was sent.</div>}
              {refund.parts.map((part, index) => (
                <div key={index}>
                  <Amount {...refundTopic(refund)} amount={part.amount} /> to {cardText(part)}: {partStatusWords[part.status]}
                  {part.reason && `. ${part.reason}`}
                </div>
              ))}
              {refund.demo && <DemoTag kind="refund" />}
              {refund.status !== 'CLOSED' && (
                <div>
                  <MuiLink component={Link} to={`/refunds/${refund.id}`} sx={{ display: 'inline-block', py: 0.5 }}>
                    See this refund
                  </MuiLink>
                </div>
              )}
            </>
          ),
          amount: refund.amount,
        }))}
      />
    </Section>
  )
}

const refundTopic = ({ id }: Refund) => ({ subject: { kind: 'REFUND', id }, title: 'Refund' }) as const
