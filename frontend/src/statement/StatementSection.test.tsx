import { screen, waitFor, within } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { apiError, broker, fakeApi, json, policyholder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { correctedPolicy, correctedStatement, correctionSentence } from '../test/samples'

const ME = 'GET /api/auth/me'
const POLICY = 'GET /api/policies/1'
const STATEMENT = 'GET /api/policies/1/statement'

it.each([
  ['broker', broker],
  ['policyholder', policyholder],
])('shows the %s the original charge, its reversal and the corrected charge', async (_name, user) => {
  fakeApi({
    [ME]: [json(200, user)],
    [POLICY]: [json(200, correctedPolicy)],
    [STATEMENT]: [json(200, correctedStatement)],
  })
  renderApp('/policies/1')

  const statement = await screen.findByRole('table', { name: 'Statement' })
  expect(within(statement).getAllByRole('row').map((row) => row.textContent)).toEqual([
    'DateWhat happenedAmountBalance after',
    'Jan 1, 2026Charge: General liability$3,650.00 x 365 / 365 days = $3,650.00Covered from Jan 1, 2026.' +
      '$3,650.00$3,650.00',
    'Jan 1, 2026Payment, Visa ending in 4242-$3,650.00$0.00',
    'Jun 15, 2026Original charge: Hired and non-owned auto$1,825.00 x 200 / 365 days = $1,000.00' +
      'Covered from Jun 15, 2026. Taken back on Jul 6, 2026.$1,000.00$1,000.00',
    'Jun 15, 2026Payment, Mastercard ending in 4444-$1,000.00$0.00',
    'Jul 6, 2026Reversal of the charge: Hired and non-owned auto$1,825.00 x 200 / 365 days = $1,000.00' +
      'Takes back the charge of Jun 15, 2026.-$1,000.00-$1,000.00',
    'Jul 6, 2026Corrected charge: Hired and non-owned auto$1,825.00 x 207 / 365 days = $1,035.00' +
      'Covered from Jun 8, 2026. Reason: The car was rented a week earlier.$1,035.00$35.00',
    'Still to pay$35.00',
  ])
})

it('puts the sentence right above the amount, and then the next step', async () => {
  fakeApi({ [ME]: [json(200, policyholder)], [POLICY]: [json(200, correctedPolicy)] })
  renderApp('/policies/1')

  const panel = await screen.findByRole('region', { name: 'Pay the difference' })
  expect(panel.textContent).toMatch(
    new RegExp(`^${correctionSentence.replace(/[.$]/g, '\\$&')}Amount due\\$35\\.00Pay the difference.*Pay \\$35\\.00`),
  )
})

it('has no pay button for an amount that is too small for a card', async () => {
  const account = { amountDue: '0.03', credit: '0.00', inProgress: '0.00', tooSmallToPay: true }
  fakeApi({ [ME]: [json(200, policyholder)], [POLICY]: [json(200, { ...correctedPolicy, account })] })
  renderApp('/policies/1')

  expect(
    await screen.findByText('$0.03 due, too small to pay by card. It is added to your next payment.'),
  ).toBeTruthy()
  expect(screen.queryByRole('button', { name: /Pay/ })).toBeNull()
})

it('shows a change by someone else without a reload', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const before = { ...correctedPolicy, corrections: [], openLines: [], account: { ...correctedPolicy.account, amountDue: '0.00' } }
  const api = fakeApi({
    [ME]: [json(200, policyholder)],
    [POLICY]: [json(200, before), json(200, correctedPolicy)],
    [STATEMENT]: [json(200, { lines: correctedStatement.lines.slice(0, 4), balance: '0.00' }), json(200, correctedStatement)],
  })
  renderApp('/policies/1')
  await screen.findByText('Nothing is due')

  await vi.advanceTimersByTimeAsync(15_000)

  expect(await screen.findByRole('button', { name: 'Pay $35.00' })).toBeTruthy()
  await waitFor(() => expect(screen.getByText('Still to pay')).toBeTruthy())
  // Asked again because the policy changed, not every few seconds.
  await vi.advanceTimersByTimeAsync(45_000)
  expect(api.count(STATEMENT)).toBe(2)
})

it('asks nothing while the tab is hidden, and at once on return', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const api = fakeApi({ [ME]: [json(200, policyholder)], [POLICY]: [json(200, correctedPolicy)] })
  renderApp('/policies/1')
  await screen.findByRole('button', { name: 'Pay $35.00' })
  const asked = api.count(POLICY)

  const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden')
  window.dispatchEvent(new Event('visibilitychange'))
  await vi.advanceTimersByTimeAsync(120_000)
  expect(api.count(POLICY)).toBe(asked)

  visibility.mockReturnValue('visible')
  window.dispatchEvent(new Event('visibilitychange'))
  await waitFor(() => expect(api.count(POLICY)).toBe(asked + 1))
})

it('can try again when the statement did not load', async () => {
  fakeApi({
    [ME]: [json(200, broker)],
    [POLICY]: [json(200, correctedPolicy)],
    [STATEMENT]: [apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'), json(200, correctedStatement)],
  })
  renderApp('/policies/1')

  expect((await screen.findByRole('alert')).textContent).toContain('Something went wrong on our side.')
  screen.getByRole('button', { name: 'Try again' }).click()

  expect(await screen.findByRole('table', { name: 'Statement' })).toBeTruthy()
})
