import Box from '@mui/material/Box'
import { Outlet } from 'react-router'
import { NotFoundMessage } from '../components/NotFoundMessage'
import { PageHeading } from '../components/PageHeading'
import { useUser } from './UserContext'

/** For pages that only make sense for a broker. The server checks every request in any case. */
export function BrokerOnly() {
  if (useUser().role === 'BROKER') {
    return <Outlet />
  }
  return (
    <>
      <PageHeading title="Page not found">Page not found</PageHeading>
      <Box sx={{ mt: 2 }}>
        <NotFoundMessage />
      </Box>
    </>
  )
}
