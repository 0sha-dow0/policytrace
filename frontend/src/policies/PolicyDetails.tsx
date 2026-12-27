import { Fact, Facts } from '../components/Facts'
import { Formula } from '../components/Formula'
import { Section } from '../components/Section'
import { formatDate } from '../format/dates'
import { formatLimit } from '../format/money'
import { useUser } from '../session/UserContext'
import type { Policy } from './policies'

/** The fixed terms of a policy, and where its main price comes from. */
export function PolicyDetails({ policy }: { policy: Policy }) {
  const isBroker = useUser().role === 'BROKER'
  return (
    <Section id="details" title="Details">
      <Facts>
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
      </Facts>
    </Section>
  )
}
