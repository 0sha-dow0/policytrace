import type { ReactNode } from 'react'
import Typography from '@mui/material/Typography'
import type { LiveAnswer } from '../api/useLiveAnswer'
import { AmountTable } from '../components/AmountTable'
import { Formula } from '../components/Formula'
import { LivePanel, PanelTotal } from '../components/LivePanel'
import { formatDate } from '../format/dates'
import { formatMoney } from '../format/money'
import type { Quote } from './quotes'

type Props = {
  price: LiveAnswer<Quote>
  /** What is still missing before there can be a price. */
  missing: string
  children: ReactNode
}

/** The price of the policy that is being put together, with every formula, and the button to issue it. */
export function PricePanel({ price, missing, children }: Props) {
  return (
    <LivePanel
      id="price"
      title="Price"
      live={price}
      missing={missing}
      announce={(quote) => `Total for the year: ${formatMoney(quote.total)}`}
      footer={children}
    >
      {(quote) => (
        <>
          <Typography variant="body2">
            One year, from {formatDate(quote.startDate)} to {formatDate(quote.endDate)}.
          </Typography>
          <AmountTable
            labelledBy="price"
            headings={['Coverage', 'Premium']}
            lines={quote.coverages.map((coverage) => ({
              key: coverage.code,
              label: coverage.name,
              details:
                coverage.code === 'GENERAL_LIABILITY' ? (
                  <>
                    <Formula>{quote.basePriceFormula}</Formula>
                    <br />
                    <Formula>{coverage.formula}</Formula>
                  </>
                ) : (
                  <Formula>{coverage.formula}</Formula>
                ),
              amount: coverage.charge,
            }))}
          />
          <PanelTotal label="Total for the year" amount={quote.total} />
        </>
      )}
    </LivePanel>
  )
}
