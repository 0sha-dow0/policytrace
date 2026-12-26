import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { Formula } from '../components/Formula'
import { Section } from '../components/Section'
import { formatDate } from '../format/dates'
import { formatLimit } from '../format/money'
import { useUser } from '../session/UserContext'
import { amountStyle } from '../theme'
import type { Policy } from './policies'

/** The fixed terms of a policy, and where its main price comes from. */
export function PolicyDetails({ policy }: { policy: Policy }) {
  const isBroker = useUser().role === 'BROKER'
  return (
    <Section id="details" title="Details">
      <Box component="dl" sx={{ m: 0, display: 'grid', gap: 2.5 }}>
        {isBroker && (
          <Fact
            name="Customer"
            value={policy.customer.businessName}
            hint={`Logs in with ${policy.customer.contactEmail}`}
          />
        )}
        <Fact
          name="Policy period"
          value={`${formatDate(policy.startDate)} to ${formatDate(policy.endDate)}`}
          hint={`${policy.termDays} days. The end date itself is not covered.`}
        />
        <Fact
          name="Coverage limit"
          value={formatLimit(policy.limitAmount)}
          hint="The most this policy pays for one claim."
        />
        <Fact
          name="Price of the main coverage"
          value={<Formula>{policy.basePriceFormula}</Formula>}
          hint="Yearly sales, divided by 1,000, times the rate for this kind of business, times a factor for the limit."
        />
      </Box>
    </Section>
  )
}

function Fact({ name, value, hint }: { name: string; value: ReactNode; hint: string }) {
  return (
    <div>
      <Typography component="dt" variant="body2" sx={{ fontWeight: 600 }}>
        {name}
      </Typography>
      <Box component="dd" sx={{ m: 0 }}>
        <Typography sx={{ ...amountStyle, overflowWrap: 'anywhere' }}>{value}</Typography>
        <Typography variant="body2" color="textSecondary" sx={{ overflowWrap: 'anywhere' }}>
          {hint}
        </Typography>
      </Box>
    </div>
  )
}
