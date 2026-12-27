import Box from '@mui/material/Box'
import MuiLink from '@mui/material/Link'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { PageHeading } from '../components/PageHeading'
import { QueryContent } from '../components/QueryContent'
import { Section } from '../components/Section'
import { ExplainArea } from '../explain/ExplainArea'
import { isZero } from '../format/money'
import { useUser } from '../session/UserContext'
import { CoverageSection } from './CoverageSection'
import { NextStepPanel } from './NextStepPanel'
import { policyListQuery, policyQuery, type PolicySummary } from './policies'
import { PolicyList } from './PolicyList'
import { StatusChip } from './StatusChip'

/** The policyholder's start page: the policy that needs something from them comes first. */
export function PolicyholderHome() {
  const user = useUser()
  const policies = useQuery(policyListQuery)
  return (
    <>
      <PageHeading title="Home">{user.customerName ?? 'Your policies'}</PageHeading>
      <Box sx={{ mt: 3 }}>
        <QueryContent query={policies}>
          {(list) => {
            const first = mostUrgent(list)
            return first ? (
              <Box sx={{ display: 'grid', gap: 5 }}>
                <PolicyAtAGlance key={first.id} policy={first} />
                {list.length > 1 && (
                  <Section id="all-policies" title="All your policies">
                    <PolicyList policies={list} labelledBy="all-policies" />
                  </Section>
                )}
              </Box>
            ) : (
              <Typography sx={{ maxWidth: '60ch' }}>
                You have no policies yet. Your broker creates a policy for you. It then appears here, ready to read
                and sign.
              </Typography>
            )
          }}
        </QueryContent>
      </Box>
    </>
  )
}

/** Something to sign or pay first, then money that goes back, then a policy in force, then the newest one. */
function mostUrgent(policies: PolicySummary[]): PolicySummary | undefined {
  return (
    policies.find((policy) => policy.status === 'AWAITING_SIGNATURE' || policy.status === 'AWAITING_PAYMENT') ??
    policies.find((policy) => !isZero(policy.amountDue)) ??
    policies.find((policy) => !isZero(policy.credit)) ??
    policies.find((policy) => policy.status === 'ACTIVE') ??
    policies[0]
  )
}

function PolicyAtAGlance({ policy: { id, number, status, startDate } }: { policy: PolicySummary }) {
  const policy = useQuery(policyQuery(id))
  return (
    <Box>
      <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: 2, rowGap: 1, mb: 2 }}>
        <Typography>
          General liability policy{' '}
          <MuiLink component={Link} to={`/policies/${id}`}>
            {number}
          </MuiLink>
        </Typography>
        <StatusChip policy={{ status, startDate }} />
      </Box>
      <QueryContent query={policy}>
        {(details) => (
          <ExplainArea policy={details}>
            <Box sx={{ display: 'grid', gap: 5 }}>
              <NextStepPanel policy={details} />
              <Box>
                <CoverageSection policy={details} />
                <MuiLink component={Link} to={`/policies/${id}`} sx={{ display: 'inline-block', mt: 2, py: 0.5 }}>
                  See all charges, payments and documents
                </MuiLink>
              </Box>
            </Box>
          </ExplainArea>
        )}
      </QueryContent>
    </Box>
  )
}
