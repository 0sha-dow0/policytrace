import { fireEvent, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { fakeApi, loggedOut } from './test/fakeApi'
import { renderApp } from './test/renderApp'
import { routes } from './routes'

describe('addresses', () => {
  it('shows a not found page with a way back', async () => {
    fakeApi({ 'GET /api/auth/me': [loggedOut] })
    const { router } = renderApp('/nowhere')

    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeTruthy()
    fireEvent.click(screen.getByRole('link', { name: 'Go to the start page' }))

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/login')
  })

  it('shows a message instead of a blank screen when a page breaks', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    const Broken = () => {
      throw new Error('broken on purpose')
    }
    renderApp('/', [{ ...routes[0], children: [{ path: '/', element: <Broken /> }] }] as typeof routes)

    expect(await screen.findByRole('heading', { name: 'Something went wrong' })).toBeTruthy()
  })
})
