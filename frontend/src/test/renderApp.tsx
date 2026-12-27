import { render } from '@testing-library/react'
import { createMemoryRouter, type RouteObject } from 'react-router'
import { App } from '../App'
import { routes as appRoutes } from '../routes'
import { createQueryClient } from '../session/session'

export function renderApp(address: string, routes: RouteObject[] = appRoutes) {
  const router = createMemoryRouter(routes, { initialEntries: [address] })
  const queryClient = createQueryClient()
  const { unmount } = render(<App router={router} queryClient={queryClient} />)
  return { router, queryClient, unmount }
}
