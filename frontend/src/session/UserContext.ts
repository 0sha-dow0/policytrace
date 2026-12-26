import { createContext, useContext } from 'react'
import type { User } from '../api/auth'

export const UserContext = createContext<User | null>(null)

/** The signed-in person. Only for pages inside RequireLogin. */
export function useUser(): User {
  const user = useContext(UserContext)
  if (!user) {
    throw new Error('useUser needs a page inside RequireLogin')
  }
  return user
}
