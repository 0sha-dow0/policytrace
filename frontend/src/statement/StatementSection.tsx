import { useEffect } from 'react'
import { useTheme } from '@mui/material/styles'
import Table from '@mui/material/Table'
import TableBody from '@mui/material/TableBody'
import TableCell from '@mui/material/TableCell'
import TableFooter from '@mui/material/TableFooter'
import TableHead from '@mui/material/TableHead'
import TableRow from '@mui/material/TableRow'
import Typography from '@mui/material/Typography'
import useMediaQuery from '@mui/material/useMediaQuery'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Formula } from '../components/Formula'
import { QueryContent } from '../components/QueryContent'
import { Section } from '../components/Section'
import { formatDate } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import { statementQuery, type Policy } from '../policies/policies'
import { amountStyle, colors } from '../theme'
import type { EntryLine, Statement, StatementLine } from './statement'

/** Every charge, payment and refund in order, with what was owed after each. */
export function StatementSection({ policy }: { policy: Policy }) {
  const client = useQueryClient()
  const statement = useQuery(statementQuery(policy.id))

  // The policy object only changes when something in it did. Then there may be new lines.
  useEffect(() => {
    void client.invalidateQueries(statementQuery(policy.id))
  }, [client, policy])

  return (
    <Section
      id="statement"
      title="Statement"
      note="Nothing is ever deleted. A wrong charge is taken back with a reversal, then the right amount is charged."
    >
      <QueryContent query={statement}>
        {(statement) =>
          statement.lines.length === 0 ? (
            <Typography>
              {policy.status === 'AWAITING_SIGNATURE'
                ? 'Nothing yet. The premium is charged once the policy is signed.'
                : 'Nothing was charged.'}
            </Typography>
          ) : (
            <StatementTable statement={statement} />
          )
        }
      </QueryContent>
    </Section>
  )
}

/** The wrong charge, its reversal and the right charge have the same background, a little wider than the text. */
const correctionRow = {
  bgcolor: colors.mist,
  '& td:first-of-type': { boxShadow: `-12px 0 0 ${colors.mist}` },
  '& td:last-of-type': { boxShadow: `12px 0 0 ${colors.mist}` },
}

/** Four columns on a laptop. On a phone the date and the balance move into the other two. */
function StatementTable({ statement: { lines, balance } }: { statement: Statement }) {
  const narrow = useMediaQuery(useTheme().breakpoints.down('sm'))
  const amountCell = { ...amountStyle, whiteSpace: 'nowrap', verticalAlign: 'top' }
  const reversedBy = new Map(
    lines.filter((line) => line.kind === 'ENTRY').map((entry) => [entry.reversesId, entry] as const),
  )
  return (
    <Table aria-labelledby="statement">
      <TableHead>
        <TableRow>
          {!narrow && <TableCell>Date</TableCell>}
          <TableCell>What happened</TableCell>
          <TableCell align="right">Amount</TableCell>
          {!narrow && <TableCell align="right">Balance after</TableCell>}
        </TableRow>
      </TableHead>
      <TableBody>
        {lines.map((line) => {
          const reversal = line.kind === 'ENTRY' ? reversedBy.get(line.id) : undefined
          const isCorrection = reversal || line.type === 'REVERSAL' || line.type === 'REBILL'
          return (
            <TableRow key={`${line.kind}-${line.id}`} sx={isCorrection ? correctionRow : undefined}>
              {!narrow && <TableCell sx={amountCell}>{formatDate(line.date)}</TableCell>}
              <TableCell sx={{ overflowWrap: 'anywhere' }}>
                {narrow && (
                  <Typography variant="body2" color="textSecondary" sx={amountStyle}>
                    {formatDate(line.date)}
                  </Typography>
                )}
                <LineText line={line} lines={lines} reversedBy={reversal} />
              </TableCell>
              <TableCell align="right" sx={amountCell}>
                {formatMoney(line.amount)}
                {narrow && (
                  <Typography variant="body2" color="textSecondary">
                    Balance {formatMoney(line.balance)}
                  </Typography>
                )}
              </TableCell>
              {!narrow && (
                <TableCell align="right" sx={amountCell}>
                  {formatMoney(line.balance)}
                </TableCell>
              )}
            </TableRow>
          )
        })}
      </TableBody>
      <TableFooter>
        <TableRow sx={{ '& td': { border: 0, borderTop: `2px solid ${colors.ink}`, color: colors.ink, fontWeight: 700 } }}>
          <TableCell colSpan={narrow ? 1 : 3}>
            {isZero(balance) ? 'Nothing is due' : balance.startsWith('-') ? 'Credit of the customer' : 'Still to pay'}
          </TableCell>
          <TableCell align="right" sx={amountCell}>
            {formatMoney(balance)}
          </TableCell>
        </TableRow>
      </TableFooter>
    </Table>
  )
}

type LineProps = { line: StatementLine; lines: StatementLine[]; reversedBy?: EntryLine }

function LineText({ line, lines, reversedBy }: LineProps) {
  if (line.kind !== 'ENTRY') {
    return line.title
  }
  const reversed = lines.find((other) => other.kind === 'ENTRY' && other.id === line.reversesId)
  const notes = [
    reversed && `Takes back the ${isNegative(reversed) ? 'credit' : 'charge'} of ${formatDate(reversed.date)}.`,
    ['PREMIUM', 'ENDORSEMENT', 'REBILL'].includes(line.type) &&
      line.effectiveDate &&
      `Covered from ${formatDate(line.effectiveDate)}.`,
    reversedBy && `Taken back on ${formatDate(reversedBy.date)}.`,
    line.reason && `Reason: ${line.reason}`,
  ].filter(Boolean)
  return (
    <>
      <strong>{kindOf(line, reversedBy !== undefined)}</strong>
      {line.type !== 'EARLY_CANCELLATION_FEE' && `: ${line.title}`}
      <Typography component="div" variant="body2" color="textSecondary" sx={{ ...amountStyle, mt: 0.25 }}>
        <Formula>{line.formula}</Formula>
        {notes.length > 0 && <div>{notes.join(' ')}</div>}
      </Typography>
    </>
  )
}

function isNegative({ amount }: { amount: string }): boolean {
  return amount.startsWith('-')
}

/** The first words of a line. They have to tell a stranger what it is. */
function kindOf({ type }: EntryLine, wasReversed: boolean): string {
  switch (type) {
    case 'PREMIUM':
    case 'ENDORSEMENT':
      return wasReversed ? 'Original charge' : 'Charge'
    case 'REVERSAL':
      return 'Reversal'
    case 'REBILL':
      return 'Corrected charge'
    case 'CANCELLATION_CREDIT':
      return 'Credit for unused days'
    case 'EARLY_CANCELLATION_FEE':
      return 'Early cancellation fee'
  }
}
