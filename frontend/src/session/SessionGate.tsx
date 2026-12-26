import { Outlet } from 'react-router'
import { LoadingPage } from '../pages/LoadingPage'
import { ServerDownPage } from '../pages/ServerDownPage'
import { useSessionQuery } from './session'

/** Finds out who is signed in before any page that depends on it is shown. */
export function SessionGate() {
  const session = useSessionQuery()

  if (session.data) {
    return <Outlet />
  }
  if (session.isError) {
    return <ServerDownPage error={session.error} onTryAgain={() => void session.refetch()} />
  }
  return <LoadingPage />
}
