import Box from '@mui/material/Box'
import MuiLink from '@mui/material/Link'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { QueryContent } from '../components/QueryContent'
import { NextStepPanel } from './NextStepPanel'
import { policyQuery } from './policies'

/** What is next for a policy, on the pages people come back to. */
export function PolicyNextStep({ policyId }: { policyId: number }) {
  const policy = useQuery(policyQuery(policyId))
  return (
    <Box sx={{ width: '100%' }}>
      <QueryContent query={policy}>
        {(policy) => (
          <Box sx={{ display: 'grid', gap: 3, justifyItems: 'start', '& > section': { width: '100%' } }}>
            <NextStepPanel policy={policy} explainFailure={false} />
            <MuiLink component={Link} to={`/policies/${policy.id}`} sx={{ py: 0.5 }}>
              See policy {policy.number}
            </MuiLink>
          </Box>
        )}
      </QueryContent>
    </Box>
  )
}
