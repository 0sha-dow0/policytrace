import Typography from '@mui/material/Typography'
import { AmountTable } from '../components/AmountTable'
import { Formula } from '../components/Formula'
import { Section } from '../components/Section'
import { formatDate } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import type { Policy } from './policies'

/** Every charge that is still open, with the calculation behind it. */
export function AmountDueSection({ policy }: { policy: Policy }) {
  const { openLines, account } = policy
  if (openLines.length === 0) {
    return (
      <Section id="amount-due" title="Amount due">
        <Typography>{nothingDue(policy)}</Typography>
      </Section>
    )
  }
  return (
    <Section id="amount-due" title="Amount due" note="Each charge is the yearly price for the days that are covered.">
      <AmountTable
        labelledBy="amount-due"
        headings={['Charge', 'Amount']}
        lines={openLines.map((line) => ({
          key: line.id,
          label: line.coverageName,
          details: (
            <>
              <Formula>{line.formula}</Formula>
              <br />
              Charged on {formatDate(line.recordedOn)}
            </>
          ),
          amount: line.amount,
        }))}
        total={{ label: 'Total due', amount: account.amountDue }}
      />
    </Section>
  )
}

function nothingDue({ status, account }: Policy): string {
  if (!isZero(account.inProgress)) {
    return `A payment of ${formatMoney(account.inProgress)} is in progress. Nothing else is due.`
  }
  return status === 'AWAITING_SIGNATURE'
    ? 'Nothing yet. The premium is charged once the policy is signed.'
    : 'Nothing is due.'
}
