import type { ReactNode } from 'react'
import Typography from '@mui/material/Typography'
import type { LiveAnswer } from '../api/useLiveAnswer'
import { AmountTable } from '../components/AmountTable'
import { Formula } from '../components/Formula'
import { LivePanel, PanelTotal } from '../components/LivePanel'
import { formatMoney, isZero } from '../format/money'
import type { CorrectionPreview } from './previews'

type Props = { preview: LiveAnswer<CorrectionPreview>; missing: string }

/** Old, new and difference of a corrected charge, then what the customer owes and reads afterwards. */
export function CorrectionPanel({ preview, missing }: Props) {
  return (
    <LivePanel
      id="what-changes"
      title="What changes"
      live={preview}
      missing={missing}
      announce={({ difference, ...after }) => `Difference: ${formatMoney(difference)}. ${afterwards(after)}`}
    >
      {(answer) => (
        <>
          <AmountTable
            labelledBy="what-changes"
            headings={[answer.coverageName, 'Amount']}
            lines={[
              {
                key: 'old',
                label: 'Charged now',
                details: <Formula>{answer.oldFormula}</Formula>,
                amount: answer.oldCharge,
              },
              {
                key: 'new',
                label: 'Corrected charge',
                details: (
                  <>
                    {answer.basePriceFormula && (
                      <>
                        <Formula>{answer.basePriceFormula}</Formula>
                        <br />
                      </>
                    )}
                    <Formula>{answer.newFormula}</Formula>
                  </>
                ),
                amount: answer.newCharge,
              },
            ]}
            total={{ label: 'Difference', amount: answer.difference }}
          />
          <AmountAfterwards {...answer} />
          <CustomerReads>{answer.sentence}</CustomerReads>
        </>
      )}
    </LivePanel>
  )
}

type After = { amountDueAfter: string; creditAfter: string }

export function AmountAfterwards({ amountDueAfter, creditAfter }: After) {
  return isZero(creditAfter) ? (
    <PanelTotal label="Due afterwards" amount={amountDueAfter} />
  ) : (
    <PanelTotal label="Credit afterwards" amount={creditAfter} />
  )
}

export function afterwards({ amountDueAfter, creditAfter }: After): string {
  return isZero(creditAfter)
    ? `Due afterwards: ${formatMoney(amountDueAfter)}`
    : `Credit afterwards: ${formatMoney(creditAfter)}`
}

function CustomerReads({ children }: { children: ReactNode }) {
  return (
    <Typography variant="body2" sx={{ mt: 1.5 }}>
      <strong>The customer reads:</strong> {children}
    </Typography>
  )
}
