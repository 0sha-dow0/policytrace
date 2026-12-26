import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { AmountTable } from '../components/AmountTable'
import { fieldErrors } from '../components/fieldErrors'
import { Formula } from '../components/Formula'
import { RetryAlert } from '../components/RetryAlert'
import { formatDate } from '../format/dates'
import { formatMoney } from '../format/money'
import { amountStyle, colors, visuallyHidden } from '../theme'
import type { LivePrice, Quote } from './quotes'

type Props = {
  price: LivePrice
  /** What is still missing before there can be a price. */
  missing: string
  children: ReactNode
}

/** The price of the policy that is being put together, with every formula, and the button to issue it. */
export function PricePanel({ price, missing, children }: Props) {
  const shown = price.state === 'ready' ? price.price : price.state === 'updating' ? price.lastPrice : undefined
  const updating = price.state === 'updating'
  return (
    <Box
      component="section"
      aria-labelledby="price"
      sx={{ bgcolor: colors.mist, borderRadius: 2, p: { xs: 2.5, md: 3 } }}
    >
      <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 2 }}>
        <Typography variant="h2" id="price">
          Price
        </Typography>
        <Typography variant="body2" aria-hidden="true">
          {updating && 'Updating'}
        </Typography>
      </Box>
      <Box role="status" sx={visuallyHidden}>
        {announcement(price)}
      </Box>
      <Box sx={{ mt: 1.5, display: 'grid', gap: 2.5 }}>
        {price.state === 'incomplete' && <Typography>{missing}</Typography>}
        {updating && !shown && <Typography>Working out the price.</Typography>}
        {price.state === 'failed' && <PriceProblem {...price} />}
        {shown && (
          <Box aria-busy={updating} sx={{ opacity: updating ? 0.45 : 1 }}>
            <QuoteDetails quote={shown} />
          </Box>
        )}
        {children}
      </Box>
    </Box>
  )
}

function PriceProblem({ error, tryAgain }: Extract<LivePrice, { state: 'failed' }>) {
  return Object.keys(fieldErrors(error)).length > 0 ? (
    <Typography>There is no price yet. Please fix the marked field first.</Typography>
  ) : (
    <RetryAlert error={error} onTryAgain={tryAgain} />
  )
}

function QuoteDetails({ quote }: { quote: Quote }) {
  return (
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
      <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 2, mt: 2 }}>
        <Typography sx={{ fontWeight: 600 }}>Total for the year</Typography>
        <Typography
          sx={{
            ...amountStyle,
            fontSize: { xs: '1.75rem', md: '2rem' },
            fontWeight: 700,
            letterSpacing: '-0.02em',
          }}
        >
          {formatMoney(quote.total)}
        </Typography>
      </Box>
    </>
  )
}

function announcement(price: LivePrice): string {
  switch (price.state) {
    case 'ready':
      return `Total for the year: ${formatMoney(price.price.total)}`
    case 'updating':
      return 'Updating the price'
    default:
      return ''
  }
}
