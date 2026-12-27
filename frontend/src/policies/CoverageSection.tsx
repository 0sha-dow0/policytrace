import type { ReactNode } from 'react'
import { AmountTable } from '../components/AmountTable'
import { Section } from '../components/Section'
import { formatDate } from '../format/dates'
import { coverageHints } from './coverages'
import type { Coverage, Policy } from './policies'

const STATUS_NOTE: Record<Coverage['status'], string | null> = {
  AWAITING_SIGNATURE: 'waiting for signature',
  CONFIRMED: null,
  WITHDRAWN: 'withdrawn',
}

type Props = {
  policy: Policy
  /** Buttons for one coverage. */
  actions?: (coverage: Coverage) => ReactNode
}

export function CoverageSection({ policy, actions }: Props) {
  const someWithdrawn = policy.coverages.some((coverage) => coverage.status === 'WITHDRAWN')
  return (
    <Section
      id="coverage"
      title="Coverage"
      note="What this policy pays for. The premium is the yearly price of a coverage."
    >
      <AmountTable
        labelledBy="coverage"
        headings={['Coverage', 'Premium']}
        lines={policy.coverages.map((coverage) => ({
          key: coverage.id,
          label: coverage.name,
          details: (
            <>
              {coverageHints[coverage.code]}
              <br />
              {coverage.code === 'GENERAL_LIABILITY' ? 'Main coverage' : 'Added coverage'}, from {formatDate(coverage.effectiveDate)}
              {STATUS_NOTE[coverage.status] && `, ${STATUS_NOTE[coverage.status]}`}
            </>
          ),
          actions: actions?.(coverage),
          amount: coverage.annualPrice,
        }))}
        total={{
          label: 'Total per year',
          details: someWithdrawn ? 'Without withdrawn coverage' : undefined,
          amount: policy.annualTotal,
        }}
      />
    </Section>
  )
}
