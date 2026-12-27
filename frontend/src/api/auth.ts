import { ApiError, apiGet, apiPost } from './http'

export type Role = 'BROKER' | 'POLICYHOLDER'

export type User = {
  id: number
  email: string
  role: Role
  customerId: number | null
  customerName: string | null
  /** With demo data that a broker can reset. */
  demoMode: boolean
}

export type Credentials = {
  email: string
  password: string
}

/** The signed-in person, or null. Being logged out is a normal answer, not an error. */
export async function fetchUser(signal: AbortSignal): Promise<User | null> {
  try {
    return await apiGet<User>('/auth/me', signal)
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return null
    }
    throw error
  }
}

export function logIn(credentials: Credentials): Promise<User> {
  return apiPost<User>('/auth/login', credentials)
}

export function logOut(): Promise<void> {
  return apiPost<void>('/auth/logout')
}
