import {
  MutationCache,
  QueryCache,
  QueryClient,
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query'
import { fetchUser, logIn, logOut, type User } from '../api/auth'
import { ApiError, ServerAsleepError } from '../api/http'
import { untilAwake } from '../api/untilAwake'

/** Who is signed in. When nobody is, `ended` says how the last session stopped, if there was one. */
export type Session = { user: User } | { user: null; ended?: 'logged-out' | 'expired' }

const SESSION_KEY = ['session']

export function createQueryClient(): QueryClient {
  const client: QueryClient = new QueryClient({
    queryCache: new QueryCache({ onError: (error) => checkSessionIfLoggedOut(client, error) }),
    mutationCache: new MutationCache({
      onError: (error) => {
        checkSessionIfLoggedOut(client, error)
        checkSessionIfAsleep(client, error)
      },
    }),
    defaultOptions: {
      // By default requests pause while the browser thinks it is offline, then fire later by themselves.
      // A login must never do that, and an unreachable server has its own rules in untilAwake.
      queries: { networkMode: 'always', retry: false, staleTime: 30_000 },
      mutations: { networkMode: 'always', retry: false },
    },
  })
  return client
}

const sessionQuery = queryOptions({
  queryKey: SESSION_KEY,
  // Asked on page load, on every return to the tab, or on purpose. Tabs share one login, so another
  // person may have logged in elsewhere a moment ago. Not asked each time a component appears,
  // because then giving up on a sleeping server would start the next wait at once.
  refetchOnWindowFocus: 'always',
  refetchOnMount: false,
  queryFn: async ({ client, signal }): Promise<Session> => {
    const user = await untilAwake(fetchUser, signal)
    const before = client.getQueryData<Session>(SESSION_KEY)
    if (before?.user && before.user.id !== user?.id) {
      forgetPersonalData(client)
    }
    if (user) {
      return { user }
    }
    return { user: null, ended: before?.user ? 'expired' : before?.ended }
  },
})

export function useSessionQuery() {
  return useQuery(sessionQuery)
}

/**
 * True from a login or logout that met a sleeping server until the server answers again.
 * Later checks, such as on return to the tab, happen quietly and do not count.
 */
export function useIsWaking(attempt: { error: Error | null; submittedAt: number }): boolean {
  const session = useSessionQuery()
  const answeredSince = session.dataUpdatedAt >= attempt.submittedAt
  return attempt.error instanceof ServerAsleepError && session.isFetching && !answeredSince
}

export function useLogIn() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: logIn,
    // The variables hold the password, so they are dropped as soon as the login page is gone.
    gcTime: 0,
    onSuccess: (user) => replaceSession(client, { user }),
  })
}

export function useLogOut() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: logOut,
    onSuccess: () => replaceSession(client, { user: null, ended: 'logged-out' }),
  })
}

/** Any page can learn that the session is over. Asking who is signed in then leads to the login page. */
function checkSessionIfLoggedOut(client: QueryClient, error: Error): void {
  if (error instanceof ApiError && error.code === 'UNAUTHENTICATED') {
    void client.refetchQueries({ queryKey: SESSION_KEY })
  }
}

/**
 * A login, logout or other change that met a sleeping server is never sent again by itself. Instead we wait
 * until the server says who is signed in. Sessions live in its memory, so a restart usually means nobody is.
 */
function checkSessionIfAsleep(client: QueryClient, error: Error): void {
  if (error instanceof ServerAsleepError) {
    void client.refetchQueries({ queryKey: SESSION_KEY })
  }
}

async function replaceSession(client: QueryClient, session: Session): Promise<void> {
  // An older answer to "who is signed in" must not arrive late and overwrite this one.
  await client.cancelQueries({ queryKey: SESSION_KEY })
  forgetPersonalData(client)
  client.setQueryData<Session>(SESSION_KEY, session)
}

function forgetPersonalData(client: QueryClient): void {
  client.removeQueries({ predicate: (query) => query.queryKey[0] !== SESSION_KEY[0] })
}
