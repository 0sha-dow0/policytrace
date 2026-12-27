import Typography from '@mui/material/Typography'
import { AmountTable, type AmountLine } from '../components/AmountTable'
import { Formula } from '../components/Formula'
import { Section } from '../components/Section'
import { formatDate } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import type { OpenLine, Policy } from './policies'

/** Every line that is not settled yet, with the calculation behind it. */
export function AmountDueSection({ policy }: { policy: Policy }) {
  const { openLines, account } = policy
  if (openLines.length === 0) {
    return (
      <Section id="amount-due" title="Amount due">
        <Typography>{noOpenLines(policy)}</Typography>
      </Section>
    )
  }
  const cancelOut = isZero(account.amountDue) && isZero(account.credit)
  return (
    <Section
      id="amount-due"
      title="Amount due"
      note={
        cancelOut
          ? 'Nothing is due. A charge is never deleted. It is taken back with a second line, and together they are zero.'
          : 'Each charge is the yearly price for the days that are covered.'
      }
    >
      <AmountTable
        labelledBy="amount-due"
        headings={['Charge', 'Amount']}
        lines={openLines.map(describe)}
        total={{ label: 'Total due', amount: account.amountDue }}
      />
    </Section>
  )
}

/** A line that takes money back must never look like a charge. */
function describe({ id, type, coverageName, formula, recordedOn, amount }: OpenLine): AmountLine {
  const isReversal = type === 'REVERSAL'
  const names: Record<string, string> = {
    REVERSAL: `Reversal: ${coverageName}`,
    REBILL: `Corrected charge: ${coverageName}`,
  }
  return {
    key: id,
    label: names[type] ?? coverageName,
    details: (
      <>
        {isReversal && 'Takes back: '}
        <Formula>{formula}</Formula>
        <br />
        {isReversal ? 'Reversed' : 'Charged'} on {formatDate(recordedOn)}
      </>
    ),
    amount,
  }
}

function noOpenLines({ status, account }: Policy): string {
  if (!isZero(account.inProgress)) {
    return `${formatMoney(account.inProgress)} is still unpaid. A payment was started and is not complete yet.`
  }
  return status === 'AWAITING_SIGNATURE'
    ? 'Nothing yet. The premium is charged once the policy is signed.'
    : 'Nothing is due.'
}
