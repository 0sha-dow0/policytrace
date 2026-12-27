import { Fragment, type ReactNode } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Chip from '@mui/material/Chip'
import MuiLink from '@mui/material/Link'
import { useTheme } from '@mui/material/styles'
import Table from '@mui/material/Table'
import TableBody from '@mui/material/TableBody'
import TableCell from '@mui/material/TableCell'
import TableHead from '@mui/material/TableHead'
import TableRow from '@mui/material/TableRow'
import Typography from '@mui/material/Typography'
import useMediaQuery from '@mui/material/useMediaQuery'
import { Link } from 'react-router'
import { ActionAlert } from '../components/ActionAlert'
import { FocusedAlert } from '../components/FocusedAlert'
import { Tag } from '../components/Tag'
import { formatTime } from '../format/dates'
import { formatMoney } from '../format/money'
import { amountStyle, colors } from '../theme'
import { NotComparedError, withKeys, type ComparedRow, type KeyedRow } from './reconciliation'

type Check = {
  /** The row whose button was pressed last. */
  variables?: KeyedRow
  isPending: boolean
  error: Error | null
  start: (row: KeyedRow) => void
}

type Props = {
  rows: ComparedRow[]
  check: Check
  /** While something is compared, no other button works. */
  busy: boolean
}

type RowProps = KeyedRow & {
  /** Only for a row that does not match. */
  button: ReactNode
  /** Why the button of this row did not work. */
  problem: ReactNode
}

/** A table on a laptop, and one block for each payment or refund on anything smaller, because there are many columns. */
export function ComparedRows({ rows, check, busy }: Props) {
  const narrow = useMediaQuery(useTheme().breakpoints.down('lg'))
  const withButtons = withKeys(rows).map((keyed): RowProps => {
    const wasPressed = check.variables?.key === keyed.key
    const isChecking = wasPressed && check.isPending
    return {
      ...keyed,
      button: !keyed.row.matches && (
        <Button
          variant="outlined"
          loading={isChecking}
          disabled={busy && !isChecking}
          onClick={() => check.start(keyed)}
          sx={{ mt: 1, bgcolor: 'background.paper' }}
        >
          Check with Stripe
        </Button>
      ),
      problem: wasPressed && check.error && <Problem error={check.error} onTryAgain={() => check.start(keyed)} />,
    }
  })
  return narrow ? <Blocks rows={withButtons} /> : <RowTable rows={withButtons} />
}

function Problem({ error, onTryAgain }: { error: Error; onTryAgain: () => void }) {
  return error instanceof NotComparedError ? (
    <FocusedAlert severity="warning">
      The check with Stripe worked, but comparing again did not. Please press Compare again.
    </FocusedAlert>
  ) : (
    <ActionAlert error={error} onTryAgain={onTryAgain} />
  )
}

/** The same background as everything else that waits for somebody, a little wider than the text. */
const notMatching = {
  bgcolor: colors.blush,
  '& td:first-of-type': { boxShadow: `-12px 0 0 ${colors.blush}` },
  '& td:last-of-type': { boxShadow: `12px 0 0 ${colors.blush}` },
}

function RowTable({ rows }: { rows: RowProps[] }) {
  return (
    <Table aria-labelledby="compared" sx={{ '& td': { verticalAlign: 'top' } }}>
      <TableHead>
        <TableRow>
          <TableCell>What</TableCell>
          <TableCell>Customer</TableCell>
          <TableCell>Date</TableCell>
          <TableCell align="right">Our records</TableCell>
          <TableCell align="right">Stripe</TableCell>
          <TableCell align="right">Difference</TableCell>
          <TableCell>Id at Stripe</TableCell>
        </TableRow>
      </TableHead>
      <TableBody>
        {rows.map(({ key, row, button, problem }) => (
          <Fragment key={key}>
            <TableRow sx={row.matches ? undefined : notMatching}>
              <TableCell>
                <What {...row} />
              </TableCell>
              <TableCell sx={{ overflowWrap: 'anywhere' }}>
                {row.customer}
                <div>
                  <PolicyLink {...row} />
                </div>
              </TableCell>
              <TableCell sx={{ ...amountStyle, minWidth: 140 }}>{formatTime(row.date)}</TableCell>
              <TableCell align="right">
                <AmountAndStatus amount={row.ours} status={row.ourStatus} />
              </TableCell>
              <TableCell align="right">
                <AmountAndStatus amount={row.stripe} status={row.stripeStatus} />
              </TableCell>
              <TableCell align="right" sx={{ ...amountStyle, whiteSpace: 'nowrap' }}>
                {formatMoney(row.difference)}
              </TableCell>
              <TableCell sx={{ width: '20%' }}>
                <StripeId {...row} />
                {button}
              </TableCell>
            </TableRow>
            {problem && (
              <TableRow>
                <TableCell colSpan={7}>{problem}</TableCell>
              </TableRow>
            )}
          </Fragment>
        ))}
      </TableBody>
    </Table>
  )
}

function AmountAndStatus({ amount, status }: { amount: string; status: string }) {
  return (
    <>
      <Box component="span" sx={{ ...amountStyle, whiteSpace: 'nowrap' }}>
        {formatMoney(amount)}
      </Box>
      <Typography variant="body2" color="textSecondary">
        {status}
      </Typography>
    </>
  )
}

function Blocks({ rows }: { rows: RowProps[] }) {
  return (
    <Box
      component="ul"
      aria-labelledby="compared"
      sx={{ listStyle: 'none', m: 0, p: 0, borderTop: `1px solid ${colors.line}` }}
    >
      {rows.map(({ key, row, button, problem }) => (
        <Box
          component="li"
          key={key}
          sx={{
            py: 1.75,
            borderBottom: `1px solid ${colors.line}`,
            overflowWrap: 'anywhere',
            ...(!row.matches && { bgcolor: colors.blush, boxShadow: `-12px 0 0 ${colors.blush}, 12px 0 0 ${colors.blush}` }),
          }}
        >
          <What {...row} />
          <div>
            {row.customer}, <PolicyLink {...row} />
          </div>
          <Typography variant="body2" color="textSecondary" sx={amountStyle}>
            {formatTime(row.date)}
          </Typography>
          <Sides {...row} />
          <StripeId {...row} />
          {button && <div>{button}</div>}
          {problem && <Box sx={{ mt: 2 }}>{problem}</Box>}
        </Box>
      ))}
    </Box>
  )
}

/** Both sides below each other: who says it, the status, and the amount on the right. */
function Sides({ ours, ourStatus, stripe, stripeStatus, difference }: ComparedRow) {
  const sides = [
    ['Our records', ourStatus, ours],
    ['Stripe', stripeStatus, stripe],
    ['Difference', '', difference],
  ] as const
  return (
    <Box
      component="dl"
      sx={{
        maxWidth: 440,
        my: 1,
        display: 'grid',
        gridTemplateColumns: 'auto minmax(0, 1fr) auto',
        columnGap: 1.5,
        rowGap: 0.25,
        '& dd': { m: 0 },
      }}
    >
      {sides.map(([name, status, amount]) => (
        <Fragment key={name}>
          <dt>{name}</dt>
          {status && (
            <Box component="dd" sx={{ color: 'text.secondary' }}>
              {status}
            </Box>
          )}
          <Box component="dd" sx={{ ...amountStyle, gridColumn: 3, whiteSpace: 'nowrap', textAlign: 'right' }}>
            {formatMoney(amount)}
          </Box>
        </Fragment>
      ))}
    </Box>
  )
}

function What({ kind, demo, matches }: ComparedRow) {
  return (
    <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: 1, rowGap: 0.5 }}>
      <strong>{kind === 'PAYMENT' ? 'Payment' : 'Refund'}</strong>
      {demo && <Tag>Demo</Tag>}
      {!matches && (
        <Chip size="small" label="Does not match" sx={{ bgcolor: colors.pink, color: colors.ink, fontWeight: 600 }} />
      )}
    </Box>
  )
}

function PolicyLink({ policyId, policyNumber }: ComparedRow) {
  return (
    <MuiLink component={Link} to={`/policies/${policyId}`} sx={{ display: 'inline-block', whiteSpace: 'nowrap', py: 0.5 }}>
      {policyNumber}
    </MuiLink>
  )
}

function StripeId({ stripeId }: ComparedRow) {
  return (
    stripeId && (
      <Box component="code" sx={{ display: 'block', fontSize: '0.8125rem', overflowWrap: 'anywhere' }}>
        {stripeId}
      </Box>
    )
  )
}
