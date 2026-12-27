import { act, fireEvent, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { apiError, broker, fakeApi, html, json, loggedOut } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { summaryOf, unpaidPolicy, withdrawnPolicy } from '../test/samples'

const ME = 'GET /api/auth/me'
const LIST = 'GET /api/policies'

describe("the broker's policy list", () => {
  it('shows number, customer, status, dates and amount due', async () => {
    const other = { ...summaryOf(withdrawnPolicy), id: 7, number: 'GL-100007', customerName: 'Harbor Books' }
    fakeApi({ [ME]: [json(200, broker)], [LIST]: [json(200, [other, summaryOf(unpaidPolicy)])] })
    renderApp('/')

    const table = await screen.findByRole('table', { name: 'Policies' })
    const cells = within(table)
      .getAllByRole('row')
      .map((row) => within(row).queryAllByRole('cell').map((cell) => cell.textContent))
    expect(cells).toEqual([
      [],
      ['GL-100007', 'Harbor Books', 'Withdrawn', 'Dec 26, 2026 to Dec 26, 2027', '$0.00'],
      ['GL-100001', 'Maple Street Diner', 'Waiting for payment', 'Dec 26, 2026 to Dec 26, 2027', '$9,125.00'],
    ])
    expect(screen.getByRole('link', { name: 'GL-100001' }).getAttribute('href')).toBe('/policies/1')
    expect(screen.getByRole('link', { name: 'New policy' }).getAttribute('href')).toBe('/policies/new')
  })

  it('shows a credit instead of an amount due of zero', async () => {
    const inCredit = { ...summaryOf(unpaidPolicy), amountDue: '0.00', credit: '25.00' }
    fakeApi({ [ME]: [json(200, broker)], [LIST]: [json(200, [inCredit])] })
    renderApp('/')

    const table = await screen.findByRole('table', { name: 'Policies' })
    expect(within(table).getAllByRole('cell').at(-1)?.textContent).toBe('$25.00 credit')
  })

  it('says what to do first while it is empty', async () => {
    fakeApi({ [ME]: [json(200, broker)], [LIST]: [json(200, [])] })
    renderApp('/')

    expect(await screen.findByText(/There are no policies yet. Start with a new policy/)).toBeTruthy()
    expect(screen.getAllByRole('link', { name: 'New policy' })).toHaveLength(1)
  })

  it('shows the reason of an error and tries again', async () => {
    fakeApi({
      [ME]: [json(200, broker)],
      [LIST]: [apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side. Please try again.'), json(200, [])],
    })
    renderApp('/')

    expect((await screen.findByRole('alert')).textContent).toContain('Something went wrong on our side.')
    const tryAgain = screen.getByRole('button', { name: 'Try again' })
    tryAgain.focus()
    fireEvent.click(tryAgain)

    expect(await screen.findByText(/There are no policies yet/)).toBeTruthy()
    // The button is gone, so the focus goes to the nearest heading and not to the top of the page.
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Policies' }))
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('waits for a server that fell asleep and explains the wait', async () => {
    vi.useFakeTimers()
    fakeApi({ [ME]: [json(200, broker)], [LIST]: [html(200), html(200), json(200, [summaryOf(unpaidPolicy)])] })
    renderApp('/')
    const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms))

    await pass(3_200)
    expect(screen.getByText('Starting the demo server, this can take about a minute.')).toBeTruthy()
    await pass(3_000)

    expect(screen.getByRole('link', { name: 'GL-100001' })).toBeTruthy()
    expect(screen.queryByText(/Starting the demo server/)).toBeNull()
  })

  it('leads to the login page when the session is over', async () => {
    fakeApi({ [ME]: [json(200, broker), loggedOut], [LIST]: [loggedOut] })
    renderApp('/')

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeTruthy()
    expect(screen.getByRole('alert').textContent).toBe('Your session ended. Please log in again.')
  })
})
