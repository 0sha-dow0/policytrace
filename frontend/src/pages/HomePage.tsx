import { PolicyholderHome } from '../policies/PolicyholderHome'
import { PolicyListPage } from '../policies/PolicyListPage'
import { useUser } from '../session/UserContext'

export function HomePage() {
  return useUser().role === 'BROKER' ? <PolicyListPage /> : <PolicyholderHome />
}
