import { Navigate, Outlet, useLocation } from 'react-router'
import { SignedInLayout } from '../components/SignedInLayout'
import { loginStateFor } from './returnPath'
import { useSessionQuery } from './session'
import { UserContext } from './UserContext'

export function RequireLogin() {
  const { data: session } = useSessionQuery()
  const location = useLocation()

  if (!session?.user) {
    // After a deliberate log out the next person starts fresh, not on the last person's page.
    const leftOnPurpose = session?.ended === 'logged-out'
    return <Navigate to="/login" replace state={leftOnPurpose ? null : loginStateFor(location)} />
  }
  return (
    <UserContext value={session.user}>
      <SignedInLayout>
        <Outlet />
      </SignedInLayout>
    </UserContext>
  )
}
