import { useRef } from 'react'
import Box from '@mui/material/Box'
import MuiLink from '@mui/material/Link'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { ApiError } from '../api/http'
import { recordId } from '../api/recordId'
import { CoverageChanges, PolicyChanges } from '../changes/PolicyChanges'
import { NotFoundMessage } from '../components/NotFoundMessage'
import { PageHeading } from '../components/PageHeading'
import { QueryContent } from '../components/QueryContent'
import { WithNumber } from '../components/WithNumber'
import { ExplainArea } from '../explain/ExplainArea'
import { DocumentsSection } from '../documents/DocumentsSection'
import { HistorySection } from '../history/HistorySection'
import { PaymentsSection } from '../payments/PaymentsSection'
import { RefundsSection } from '../refunds/RefundsSection'
import { useUser } from '../session/UserContext'
import { StatementSection } from '../statement/StatementSection'
import { BrokerActions } from './BrokerActions'
import { CoverageSection } from './CoverageSection'
import { NextStepPanel } from './NextStepPanel'
import { policyQuery, type Policy } from './policies'
import { PolicyDetails } from './PolicyDetails'
import { StatusChip } from './StatusChip'

/** One policy, for both roles. Only the actions differ. */
export function PolicyPage() {
  const id = recordId(useParams().id)
  if (id === null) {
    return (
      <>
        <PageHeading title="Policy not found">Policy not found</PageHeading>
        <Box sx={{ mt: 2 }}>
          <NotFoundMessage />
        </Box>
      </>
    )
  }
  return <PolicyById key={id} id={id} />
}

function PolicyById({ id }: { id: number }) {
  const isBroker = useUser().role === 'BROKER'
  const query = useQuery(policyQuery(id))
  const policy = query.data
  const missing = query.error instanceof ApiError && query.error.status === 404
  const title = policy ? `Policy ${policy.number}` : missing ? 'Policy not found' : 'Policy'

  return (
    <>
      <MuiLink component={Link} to="/" sx={{ display: 'inline-block', py: 0.5, mb: 1.5 }}>
        {isBroker ? 'All policies' : 'Home'}
      </MuiLink>
      <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: 2, rowGap: 1 }}>
        <PageHeading title={title}>
          <WithNumber>{title}</WithNumber>
        </PageHeading>
        {policy && <StatusChip policy={policy} />}
      </Box>
      {policy && (
        <Typography color="textSecondary" sx={{ mt: 0.5, overflowWrap: 'anywhere' }}>
          General liability for {policy.customer.businessName}
        </Typography>
      )}
      <Box sx={{ mt: 3 }}>
        <QueryContent query={query}>{(policy) => <PolicyContent policy={policy} />}</QueryContent>
      </Box>
    </>
  )
}

function PolicyContent({ policy }: { policy: Policy }) {
  const isBroker = useUser().role === 'BROKER'
  const nextStepHeading = useRef<HTMLHeadingElement>(null)
  return (
    <ExplainArea policy={policy}>
      <NextStepPanel policy={policy} headingRef={nextStepHeading}>
        {isBroker && <BrokerActions policy={policy} focusAfterChange={nextStepHeading} />}
      </NextStepPanel>
      <Box
        sx={{
          mt: { xs: 5, md: 6 },
          display: 'grid',
          gridTemplateColumns: { md: 'minmax(0, 1fr) 300px' },
          columnGap: 8,
          rowGap: 5,
          alignItems: 'start',
        }}
      >
        <Box sx={{ display: 'grid', gap: 5, minWidth: 0 }}>
          {isBroker && <PolicyChanges policy={policy} focusAfterChange={nextStepHeading} />}
          <CoverageSection
            policy={policy}
            actions={
              isBroker
                ? (coverage) => (
                    <CoverageChanges policy={policy} coverage={coverage} focusAfterChange={nextStepHeading} />
                  )
                : undefined
            }
          />
          <StatementSection policy={policy} />
          <PaymentsSection payments={policy.payments} />
          <RefundsSection refunds={policy.refunds} />
          <DocumentsSection policyId={policy.id} documents={policy.documents} />
          <HistorySection policy={policy} />
        </Box>
        <PolicyDetails policy={policy} />
      </Box>
    </ExplainArea>
  )
}
