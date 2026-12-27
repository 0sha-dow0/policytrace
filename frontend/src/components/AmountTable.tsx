import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Table from '@mui/material/Table'
import TableBody from '@mui/material/TableBody'
import TableCell from '@mui/material/TableCell'
import TableFooter from '@mui/material/TableFooter'
import TableHead from '@mui/material/TableHead'
import TableRow from '@mui/material/TableRow'
import Typography from '@mui/material/Typography'
import { Amount } from '../explain/Amount'
import type { Topic } from '../explain/explanations'
import { formatMoney } from '../format/money'
import { amountStyle, colors } from '../theme'

export type AmountLine = {
  key: string | number
  label: ReactNode
  details?: ReactNode
  /** Buttons for this line. */
  actions?: ReactNode
} & TableAmount

/** With a topic, the amount opens its explanation. */
type TableAmount = { amount: string; topic?: Omit<Topic, 'amount'> }

type Props = {
  /** Id of the heading that names the table. */
  labelledBy: string
  headings: [what: string, amount: string]
  lines: AmountLine[]
  /** Comes from the server. The browser never adds amounts up. */
  total?: { label: string; details?: string } & TableAmount
}

/** Reads like a statement: what it is and why on the left, the amount on the right. Fits any width. */
export function AmountTable({ labelledBy, headings, lines, total }: Props) {
  const amountCell = { ...amountStyle, whiteSpace: 'nowrap', verticalAlign: 'top' }
  return (
    <Table aria-labelledby={labelledBy}>
      <TableHead>
        <TableRow>
          <TableCell>{headings[0]}</TableCell>
          <TableCell align="right">{headings[1]}</TableCell>
        </TableRow>
      </TableHead>
      <TableBody>
        {lines.map(({ key, label, details, actions, ...amount }) => (
          <TableRow key={key}>
            <TableCell sx={{ overflowWrap: 'anywhere' }}>
              {label}
              {details && (
                <Typography component="div" variant="body2" color="textSecondary" sx={{ ...amountStyle, mt: 0.25 }}>
                  {details}
                </Typography>
              )}
              {actions && (
                <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5, mt: 1, '&:empty': { display: 'none' } }}>
                  {actions}
                </Box>
              )}
            </TableCell>
            <TableCell align="right" sx={amountCell}>
              <ShownAmount {...amount} />
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
      {total && (
        <TableFooter>
          <TableRow
            sx={{ '& td': { border: 0, borderTop: `2px solid ${colors.ink}`, color: colors.ink, fontWeight: 700 } }}
          >
            <TableCell>
              {total.label}
              {total.details && (
                <Typography variant="body2" color="textSecondary">
                  {total.details}
                </Typography>
              )}
            </TableCell>
            <TableCell align="right" sx={amountCell}>
              <ShownAmount {...total} />
            </TableCell>
          </TableRow>
        </TableFooter>
      )}
    </Table>
  )
}

function ShownAmount({ amount, topic }: TableAmount) {
  return topic ? <Amount {...topic} amount={amount} /> : formatMoney(amount)
}
