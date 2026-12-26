import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import type { RouteObject } from 'react-router'
import { describe, expect, it } from 'vitest'
import { LoginPage } from '../pages/LoginPage'
import { apiError, broker, fakeApi, hang, html, json, loggedOut, noContent, policyholder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { returnToTab } from '../test/returnToTab'
import { activePolicy, summaryOf } from '../test/samples'
import { RequireLogin } from './RequireLogin'
import { SessionGate } from './SessionGate'

const ME = 'GET /api/auth/me'
const LOGIN = 'POST /api/auth/login'
const LOGOUT = 'POST /api/auth/logout'

const routesWithDeepPage: RouteObject[] = [
  {
    element: <SessionGate />,
    children: [
      { path: '/login', element: <LoginPage /> },
      {
        element: <RequireLogin />,
        children: [
          { path: '/', element: <h1>Start</h1> },
          { path: '/policies/:id', element: <h1>Policy</h1> },
        ],
      },
    ],
  },
]

const submitLogin = () => fireEvent.submit(screen.getByRole('form', { name: 'Log in' }))
const clickLogOut = () => fireEvent.click(screen.getByRole('button', { name: 'Log out' }))

describe('start page', () => {
  it('shows a broker who is signed in', async () => {
    fakeApi({ [ME]: [json(200, broker)] })
    renderApp('/')

    expect(await screen.findByRole('heading', { name: 'Policies' })).toBeTruthy()
    expect(screen.getByText('Broker')).toBeTruthy()
    expect(screen.getByText('broker@policytrace.example').textContent).toBe('Signed in as broker@policytrace.example')
  })

  it('shows a policyholder by business name', async () => {
    fakeApi({ [ME]: [json(200, policyholder)] })
    renderApp('/')

    expect(await screen.findByRole('heading', { name: 'Rosewood Bakery' })).toBeTruthy()
    expect(screen.getByText('Policyholder')).toBeTruthy()
  })
})

describe('protected pages', () => {
  it('sends logged-out people to the login page without showing an error', async () => {
    fakeApi({ [ME]: [loggedOut] })
    const { router } = renderApp('/')

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/login')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('returns to the page they asked for after login', async () => {
    fakeApi({ [ME]: [loggedOut], [LOGIN]: [json(200, broker)] })
    const { router } = renderApp('/policies/7?tab=history#june', routesWithDeepPage)
    await screen.findByRole('heading', { name: 'Log in' })

    submitLogin()

    expect(await screen.findByRole('heading', { name: 'Policy' })).toBeTruthy()
    const { pathname, search, hash } = router.state.location
    expect(pathname + search + hash).toBe('/policies/7?tab=history#june')
  })

  it('skips the login page for someone who is signed in', async () => {
    fakeApi({ [ME]: [json(200, broker)] })
    const { router } = renderApp('/login')

    expect(await screen.findByRole('heading', { name: 'Policies' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/')
  })
})

describe('logging out', () => {
  it('shows the login page and says so', async () => {
    fakeApi({ [ME]: [json(200, broker)], [LOGOUT]: [noContent] })
    renderApp('/')
    await screen.findByRole('heading', { name: 'Policies' })

    clickLogOut()

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeTruthy()
    expect(screen.getByRole('alert').textContent).toBe('You are logged out.')
  })

  it('does not hand the last page or any cached data to the next person', async () => {
    fakeApi({ [ME]: [json(200, broker)], [LOGOUT]: [noContent], [LOGIN]: [json(200, policyholder)] })
    const { router, queryClient } = renderApp('/policies/7', routesWithDeepPage)
    await screen.findByRole('heading', { name: 'Policy' })
    queryClient.setQueryData(['policies', 7], { customer: 'Harbor Books' })

    clickLogOut()
    await screen.findByRole('heading', { name: 'Log in' })
    expect(queryClient.getQueryData(['policies', 7])).toBeUndefined()

    submitLogin()
    await screen.findByRole('heading', { name: 'Start' })
    expect(router.state.location.pathname).toBe('/')
  })

  it('keeps the person signed in and shows the reason when it fails', async () => {
    fakeApi({
      [ME]: [json(200, broker)],
      [LOGOUT]: [apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side. Please try again.')],
    })
    renderApp('/')
    await screen.findByRole('heading', { name: 'Policies' })

    clickLogOut()

    expect((await screen.findByRole('alert')).textContent).toBe('Something went wrong on our side. Please try again.')
    expect(screen.getByRole('heading', { name: 'Policies' })).toBeTruthy()
  })

  it('asks the server who is signed in when the logout met a sleeping server', async () => {
    const api = fakeApi({ [ME]: [json(200, broker), loggedOut], [LOGOUT]: [html(502)] })
    renderApp('/')
    await screen.findByRole('heading', { name: 'Policies' })

    clickLogOut()

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeTruthy()
    expect(api.count(LOGOUT)).toBe(1)
  })
})

describe('when the session changes behind the page', () => {
  /** Long enough for the page to redraw if it is going to. */
  const settle = () => act(() => new Promise((resolve) => setTimeout(resolve, 50)))

  it('explains an ended session on the login page', async () => {
    fakeApi({ [ME]: [json(200, broker), loggedOut] })
    renderApp('/')
    await screen.findByRole('heading', { name: 'Policies' })

    await returnToTab()

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeTruthy()
    expect(screen.getByRole('alert').textContent).toBe('Your session ended. Please log in again.')
  })

  it('shows the new person and drops cached data after a login in a second tab, however short the absence', async () => {
    const api = fakeApi({ [ME]: [json(200, broker), json(200, policyholder)] })
    const { queryClient } = renderApp('/')
    await screen.findByRole('heading', { name: 'Policies' })
    queryClient.setQueryData(['policies'], ['Harbor Books'])

    await returnToTab()

    await waitFor(() => expect(screen.getByRole('heading', { name: 'Rosewood Bakery' })).toBeTruthy())
    expect(screen.queryByText(broker.email)).toBeNull()
    expect(queryClient.getQueryData(['policies'])).toBeUndefined()
    expect(api.count(ME)).toBe(2)
  })

  it('shows nothing of the person before, even while the answer for the new person is on its way', async () => {
    const other = { ...policyholder, id: 3, email: 'owner@harborbooks.example', customerName: 'Harbor Books' }
    const list = [{ ...summaryOf(activePolicy), number: 'GL-100009' }]
    fakeApi({
      [ME]: [json(200, policyholder), json(200, other)],
      'GET /api/policies': [json(200, list), hang],
      'GET /api/policies/1': [json(200, activePolicy), hang],
    })
    renderApp('/')
    await screen.findByRole('heading', { name: 'You are covered' })

    await returnToTab()

    await screen.findByRole('heading', { name: 'Harbor Books' })
    expect(screen.queryByText('GL-100009')).toBeNull()
    expect(screen.queryByRole('heading', { name: 'You are covered' })).toBeNull()
  })

  it('keeps showing the page while it checks', async () => {
    fakeApi({ [ME]: [json(200, broker), hang] })
    renderApp('/')
    const heading = await screen.findByRole('heading', { name: 'Policies' })

    await returnToTab()
    await settle()

    expect(screen.getByRole('heading', { name: 'Policies' })).toBe(heading)
  })

  it('keeps the notice after a failed log out while it checks', async () => {
    fakeApi({ [ME]: [json(200, broker), json(200, broker), hang], [LOGOUT]: [html(502)] })
    renderApp('/')
    await screen.findByRole('heading', { name: 'Policies' })
    clickLogOut()
    await screen.findByText('You are still logged in. Please log out again.')

    await returnToTab()
    await settle()

    expect(screen.getByText('You are still logged in. Please log out again.')).toBeTruthy()
    expect(screen.getByRole('status').textContent).toBe('')
  })
})
