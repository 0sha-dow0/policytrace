import { useState } from 'react'
import Alert from '@mui/material/Alert'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { PageHeading } from '../components/PageHeading'
import { QueryContent } from '../components/QueryContent'
import { ResetDemo } from '../demo/ResetDemo'
import { useUser } from '../session/UserContext'
import { policyListQuery } from './policies'
import { PolicyList } from './PolicyList'

const HEADING_ID = 'policies'

/** The broker's start page. */
export function PolicyListPage() {
  const policies = useQuery(policyListQuery)
  const isEmpty = policies.data?.length === 0
  const { demoMode } = useUser()
  const [wasReset, setWasReset] = useState(false)
  return (
    <>
      <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: 2 }}>
        <Box id={HEADING_ID}>
          <PageHeading title="Policies">Policies</PageHeading>
        </Box>
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
          {demoMode && <ResetDemo onStart={() => setWasReset(false)} onDone={() => setWasReset(true)} />}
          {!isEmpty && <NewPolicyButton />}
        </Box>
      </Box>
      {wasReset && (
        <Alert severity="success" sx={{ mt: 3 }}>
          The demo data was reset. Everything is as it was at the start.
        </Alert>
      )}
      <Box sx={{ mt: 3 }}>
        <QueryContent query={policies}>
          {(list) =>
            list.length === 0 ? (
              <Box sx={{ display: 'grid', gap: 2, justifyItems: 'start' }}>
                <Typography sx={{ maxWidth: '60ch' }}>
                  There are no policies yet. Start with a new policy: you choose a customer or create one, pick the
                  coverage, and see the price right away. The customer then signs and pays.
                </Typography>
                <NewPolicyButton />
              </Box>
            ) : (
              <PolicyList policies={list} labelledBy={HEADING_ID} withCustomer />
            )
          }
        </QueryContent>
      </Box>
    </>
  )
}

function NewPolicyButton() {
  return (
    <Button component={Link} to="/policies/new" variant="contained">
      New policy
    </Button>
  )
}
