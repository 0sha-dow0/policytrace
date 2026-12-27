import Box from '@mui/material/Box'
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
import { formatDate } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import { amountStyle, colors } from '../theme'
import type { PolicySummary } from './policies'
import { StatusChip } from './StatusChip'

type Props = {
  policies: PolicySummary[]
  /** Id of the heading that names the list. */
  labelledBy: string
  /** The broker sees many customers. A policyholder sees only their own policies. */
  withCustomer?: boolean
}

/** A table on a laptop, and one block for each policy on a phone. */
export function PolicyList(props: Props) {
  const narrow = useMediaQuery(useTheme().breakpoints.down('md'))
  return narrow ? <PolicyBlocks {...props} /> : <PolicyTable {...props} />
}

function PolicyTable({ policies, labelledBy, withCustomer }: Props) {
  return (
    <Table aria-labelledby={labelledBy}>
      <TableHead>
        <TableRow>
          <TableCell>Policy</TableCell>
          {withCustomer && <TableCell>Customer</TableCell>}
          <TableCell>Status</TableCell>
          <TableCell>Policy period</TableCell>
          <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
            Amount due
          </TableCell>
        </TableRow>
      </TableHead>
      <TableBody>
        {policies.map((policy) => (
          <TableRow key={policy.id}>
            <TableCell>
              <PolicyLink policy={policy} />
            </TableCell>
            {withCustomer && <TableCell sx={{ overflowWrap: 'anywhere' }}>{policy.customerName}</TableCell>}
            <TableCell>
              <StatusChip policy={policy} />
            </TableCell>
            <TableCell sx={{ ...amountStyle, whiteSpace: 'nowrap' }}>
              <Period policy={policy} />
            </TableCell>
            <TableCell align="right" sx={{ ...amountStyle, whiteSpace: 'nowrap' }}>
              {creditText(policy) ?? formatMoney(policy.amountDue)}
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}

function PolicyBlocks({ policies, labelledBy, withCustomer }: Props) {
  return (
    <Box
      component="ul"
      aria-labelledby={labelledBy}
      sx={{ listStyle: 'none', m: 0, p: 0, borderTop: `1px solid ${colors.line}` }}
    >
      {policies.map((policy) => (
        <Box
          component="li"
          key={policy.id}
          sx={{ py: 2, borderBottom: `1px solid ${colors.line}`, display: 'grid', gap: 0.75 }}
        >
          <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: 1 }}>
            <PolicyLink policy={policy} />
            <StatusChip policy={policy} />
          </Box>
          {withCustomer && <Typography sx={{ overflowWrap: 'anywhere' }}>{policy.customerName}</Typography>}
          <Typography variant="body2" color="textSecondary">
            <Period policy={policy} />
          </Typography>
          <Typography sx={amountStyle}>
            {creditText(policy) ?? `Amount due: ${formatMoney(policy.amountDue)}`}
          </Typography>
        </Box>
      ))}
    </Box>
  )
}

/** Instead of an amount due of zero, when the customer has money coming. */
function creditText({ amountDue, credit }: PolicySummary): string | null {
  return isZero(amountDue) && !isZero(credit) ? `${formatMoney(credit)} credit` : null
}

function PolicyLink({ policy }: { policy: PolicySummary }) {
  return (
    <MuiLink component={Link} to={`/policies/${policy.id}`} sx={{ whiteSpace: 'nowrap', py: 1 }}>
      {policy.number}
    </MuiLink>
  )
}

function Period({ policy }: { policy: PolicySummary }) {
  return `${formatDate(policy.startDate)} to ${formatDate(policy.endDate)}`
}
