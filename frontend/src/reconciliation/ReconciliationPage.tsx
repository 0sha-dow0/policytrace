import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Table from '@mui/material/Table'
import TableBody from '@mui/material/TableBody'
import TableCell from '@mui/material/TableCell'
import TableHead from '@mui/material/TableHead'
import TableRow from '@mui/material/TableRow'
import Typography from '@mui/material/Typography'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useAction } from '../api/useAction'
import { PageHeading } from '../components/PageHeading'
import { RetryAlert } from '../components/RetryAlert'
import { Section } from '../components/Section'
import { formatTime } from '../format/dates'
import { formatMoney } from '../format/money'
import { refreshPolicies } from '../policies/policies'
import { amountStyle, colors } from '../theme'
import { ComparedRows } from './ComparedRows'
import { checkWithStripe, comparisonQuery, NotComparedError, type Comparison, type KeyedRow } from './reconciliation'

/** Every payment and refund next to what Stripe says about it. Only for the broker. */
export function ReconciliationPage() {
  const client = useQueryClient()
  const { data, error, isFetching, refetch } = useQuery(comparisonQuery)
  const check = useAction({
    mutationFn: async ({ row }: KeyedRow) => {
      // Without an id it is no record of ours, so there is nothing to check.
      if (row.id === null) {
        await refetch({ throwOnError: true })
        return
      }
      await checkWithStripe(row)
      void refreshPolicies(client)
      const { isError } = await refetch()
      if (isError) {
        throw new NotComparedError()
      }
    },
  })
  const compareAgain = () => {
    check.reset()
    void refetch()
  }

  return (
    <>
      <PageHeading title="Compare with Stripe">Compare with Stripe</PageHeading>
      <Typography color="textSecondary" sx={{ mt: 0.5, maxWidth: '65ch' }}>
        Every payment and refund in this app, next to what Stripe says about it. These are Stripe&apos;s test records,
        and Stripe shows another date for the ones marked Demo: the day the demo data was loaded.
      </Typography>
      <Box sx={{ mt: 3, display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: 3, rowGap: 1.5 }}>
        {/* Stays in place while the text changes, so a screen reader reads each new result. */}
        <Typography component="div" role="status" sx={amountStyle}>
          {data ? (
            <Result comparison={data} />
          ) : (
            isFetching && 'Asking Stripe about each payment. This can take a few seconds.'
          )}
        </Typography>
        {data && (
          <Button
            variant="outlined"
            loading={isFetching && !check.isPending}
            disabled={check.isPending}
            onClick={compareAgain}
          >
            Compare again
          </Button>
        )}
      </Box>
      {/* A problem after "Check with Stripe" is shown at that row. */}
      {error && !isFetching && !check.isError && (
        <Box sx={{ mt: 3 }}>
          <RetryAlert error={error} onTryAgain={compareAgain} />
        </Box>
      )}
      {data && data.rows.length > 0 && (
        <Box sx={{ mt: 4, display: 'grid', gridTemplateColumns: 'minmax(0, 1fr)', gap: 5 }}>
          <Section id="totals" title="Totals" note="The difference is Stripe's amount minus ours.">
            <TotalsTable {...data} />
          </Section>
          <Section
            id="compared"
            title="All payments and refunds"
            note={
              data.notMatching > 0 &&
              'The button asks Stripe about that one again and saves the answer. If Stripe never received a refund, the button sends it. If the row still does not match, somebody has to look at it.'
            }
          >
            <ComparedRows rows={data.rows} check={check} busy={isFetching || check.isPending} />
          </Section>
        </Box>
      )}
    </>
  )
}

function Result({ comparison: { rows, notMatching, checkedAt } }: { comparison: Comparison }) {
  if (rows.length === 0) {
    return 'No payments yet.'
  }
  return (
    <>
      <Box component="strong" sx={{ fontSize: '1.1875rem' }}>
        {notMatching === 0
          ? 'Everything matches.'
          : `${notMatching} ${notMatching === 1 ? 'row does' : 'rows do'} not match.`}
      </Box>{' '}
      Compared on {formatTime(checkedAt)}.
    </>
  )
}

/** Payments and refunds side by side and not below each other, so it also fits a phone. */
function TotalsTable({ payments, refunds }: Comparison) {
  const lines: [name: string, payments: string, refunds: string][] = [
    ['Count', String(payments.count), String(refunds.count)],
    ['Our records', formatMoney(payments.ours), formatMoney(refunds.ours)],
    ['Stripe', formatMoney(payments.stripe), formatMoney(refunds.stripe)],
    ['Difference', formatMoney(payments.difference), formatMoney(refunds.difference)],
  ]
  return (
    <Table
      aria-labelledby="totals"
      sx={{
        maxWidth: 520,
        // On a small phone, millions still fit.
        '& tbody tr > *': { fontSize: { xs: '0.9375rem', sm: '1rem' } },
        '& tr > :not(:last-child)': { pr: { xs: 0.75, sm: 3 } },
        '& tbody tr:last-of-type > *': { border: 0, borderTop: `2px solid ${colors.ink}`, fontWeight: 700 },
      }}
    >
      <TableHead>
        <TableRow>
          <TableCell component="td" />
          <TableCell align="right">Payments</TableCell>
          <TableCell align="right">Refunds</TableCell>
        </TableRow>
      </TableHead>
      <TableBody>
        {lines.map(([name, ...amounts]) => (
          <TableRow key={name}>
            <TableCell component="th" scope="row">
              {name}
            </TableCell>
            {amounts.map((amount, index) => (
              <TableCell key={index} align="right" sx={{ ...amountStyle, whiteSpace: 'nowrap' }}>
                {amount}
              </TableCell>
            ))}
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}
