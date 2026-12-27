import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiError, broker, fakeApi, json, noContent, policyholder, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { returnToTab } from '../test/returnToTab'
import type { ComparedRow, Comparison } from './reconciliation'

const ME = 'GET /api/auth/me'
const COMPARE = 'GET /api/reconciliation'
const CHECK = 'POST /api/reconciliation/check'

const payment: ComparedRow = {
  kind: 'PAYMENT',
  id: 4,
  policyId: 1,
  policyNumber: 'GL-100001',
  customer: 'Rosewood Bakery',
  date: '2026-12-27T18:02:00Z',
  demo: false,
  stripeId: 'pi_made_up',
  ours: '35.00',
  stripe: '35.00',
  difference: '0.00',
  matches: true,
  ourStatus: 'Paid',
  stripeStatus: 'Paid',
}
const refund: ComparedRow = {
  ...payment,
  kind: 'REFUND',
  demo: true,
  stripeId: 're_made_up',
  ours: '1242.00',
  stripe: '1242.00',
  ourStatus: 'Refunded',
  stripeStatus: 'Refunded',
}
/** The message from Stripe got lost: the same amount, but not the same status. */
const onItsWay: ComparedRow = { ...refund, id: 7, demo: false, stripeId: 're_late', matches: false, ourStatus: 'On its way' }
const notPaid: ComparedRow = {
  ...payment,
  id: 8,
  stripeId: 'pi_unknown',
  stripe: '0.00',
  difference: '-35.00',
  matches: false,
  stripeStatus: 'Not found at Stripe',
}

const totals = { count: 1, ours: '35.00', stripe: '35.00', difference: '0.00' }
const comparison = (rows: ComparedRow[], changes: Partial<Comparison> = {}): Answer =>
  json(200, {
    checkedAt: '2026-12-27T20:04:11Z',
    payments: totals,
    refunds: { ...totals, ours: '1242.00', stripe: '1242.00' },
    notMatching: rows.filter((row) => !row.matches).length,
    rows,
    ...changes,
  } satisfies Comparison)

/** As the server says it, in GlobalExceptionHandler.java. */
const NO_ANSWER = 'Stripe did not answer. Nothing was changed. Please try again.'
const stripeDown = apiError(502, 'STRIPE_UNAVAILABLE', NO_ANSWER)

/** An answer that arrives when the test says so. */
function later(answer: Answer): { answer: Answer; arrive: () => void } {
  let arrive = () => {}
  const wait = new Promise<void>((resolve) => {
    arrive = resolve
  })
  return { answer: (...call) => wait.then(() => answer(...call)), arrive: () => arrive() }
}

function open(answers: Answer[], checks: Answer[] = [noContent]) {
  const api = fakeApi({ [ME]: [json(200, broker)], [COMPARE]: answers, [CHECK]: checks })
  renderApp('/reconciliation')
  return api
}

const rowsOf = (table: string) =>
  within(screen.getByRole('table', { name: table })).getAllByRole('row').map((row) => row.textContent)
const compared = () => rowsOf('All payments and refunds')
const button = (name: string) => screen.getByRole<HTMLButtonElement>('button', { name })
const checkButtons = () => screen.getAllByRole<HTMLButtonElement>('button', { name: /Check with Stripe/ })
/** With the keyboard. A browser takes the focus away from a button that is switched off, and jsdom does not. */
async function press(pressed: HTMLButtonElement) {
  pressed.focus()
  fireEvent.click(pressed)
  await waitFor(() => expect(pressed.disabled).toBe(true))
  pressed.blur()
}
/** The line with the result, and not the empty places for other messages. */
const result = () =>
  screen
    .getAllByRole('status')
    .map((status) => status.textContent)
    .filter(Boolean)
    .join()

/** The table needs more room than the window that jsdom pretends to have. */
function screenIs(size: 'laptop' | 'phone') {
  vi.stubGlobal('matchMedia', () => ({ matches: size === 'phone', addEventListener() {}, removeEventListener() {} }))
}

beforeEach(() => screenIs('laptop'))

it('compares each time the broker opens the page, and says that everything matches', async () => {
  const first = later(comparison([payment, refund]))
  const api = fakeApi({ [ME]: [json(200, broker)], [COMPARE]: [first.answer, comparison([payment, refund])] })
  renderApp('/')
  fireEvent.click(await screen.findByRole('link', { name: 'Compare with Stripe' }))

  expect(await screen.findByText('Asking Stripe about each payment. This can take a few seconds.')).toBeTruthy()
  expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Compare with Stripe' }))
  first.arrive()

  await screen.findByText('Everything matches.')
  expect(result()).toBe('Everything matches. Compared on Dec 27, 2026, 12:04 PM PT.')
  expect(rowsOf('Totals')).toEqual([
    'PaymentsRefunds',
    'Count11',
    'Our records$35.00$1,242.00',
    'Stripe$35.00$1,242.00',
    'Difference$0.00$0.00',
  ])
  expect(compared()).toEqual([
    'WhatCustomerDateOur recordsStripeDifferenceId at Stripe',
    'PaymentRosewood BakeryGL-100001Dec 27, 2026, 10:02 AM PT$35.00Paid$35.00Paid$0.00pi_made_up',
    'RefundDemoRosewood BakeryGL-100001Dec 27, 2026, 10:02 AM PT$1,242.00Refunded$1,242.00Refunded$0.00re_made_up',
  ])
  expect(screen.getAllByRole('link', { name: 'GL-100001' })[0]?.getAttribute('href')).toBe('/policies/1')
  expect(screen.queryByRole('button', { name: 'Check with Stripe' })).toBeNull()

  // Each comparison asks Stripe about every payment, so coming back to the tab is no reason for one.
  await returnToTab()
  expect(api.count(COMPARE)).toBe(1)
  fireEvent.click(screen.getByRole('link', { name: 'PolicyTrace, start page' }))
  await screen.findByRole('heading', { name: 'Policies' })
  fireEvent.click(screen.getByRole('link', { name: 'Compare with Stripe' }))
  await screen.findByText('Everything matches.')
  expect(api.count(COMPARE)).toBe(2)
})

it('asks for a slow comparison only once', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const slow = later(comparison([payment]))
  const api = open([slow.answer])
  await screen.findByText(/^Asking Stripe/)

  await act(() => vi.advanceTimersByTimeAsync(40_000))
  expect(api.count(COMPARE)).toBe(1)
  slow.arrive()

  expect(await screen.findByText('Everything matches.')).toBeTruthy()
})

it('keeps the old result on screen while it compares again', async () => {
  const second = later(comparison([payment], { checkedAt: '2026-12-27T20:06:00Z' }))
  open([comparison([payment]), second.answer])
  await screen.findByText('Everything matches.')

  const again = button('Compare again')
  await press(again)
  expect(within(again).getByRole('progressbar')).toBeTruthy()
  expect(result()).toContain('12:04 PM')
  expect(compared()).toHaveLength(2)
  second.arrive()

  await waitFor(() => expect(result()).toContain('12:06 PM'))
  expect(again.disabled).toBe(false)
  await waitFor(() => expect(document.activeElement).toBe(again))
})

describe('a row that does not match', () => {
  it('says so in words, and is compared again after the check', async () => {
    const check = later(noContent)
    const second = later(comparison([notPaid, { ...onItsWay, matches: true, ourStatus: 'Refunded' }]))
    const api = open(
      [comparison([onItsWay, notPaid], { payments: { ...totals, stripe: '0.00', difference: '-35.00' } }), second.answer],
      [check.answer],
    )

    expect(await screen.findByText('2 rows do not match.')).toBeTruthy()
    expect(screen.getByText(/^The button asks Stripe/).textContent).toBe(
      'The button asks Stripe about that one again and saves the answer. If Stripe never received a refund, the ' +
        'button sends it. If the row still does not match, somebody has to look at it.',
    )
    expect(rowsOf('Totals').at(-1)).toBe('Difference-$35.00$0.00')
    expect(compared().slice(1)).toEqual([
      'RefundDoes not matchRosewood BakeryGL-100001Dec 27, 2026, 10:02 AM PT' +
        '$1,242.00On its way$1,242.00Refunded$0.00re_lateCheck with Stripe',
      'PaymentDoes not matchRosewood BakeryGL-100001Dec 27, 2026, 10:02 AM PT' +
        '$35.00Paid$0.00Not found at Stripe-$35.00pi_unknownCheck with Stripe',
    ])

    await press(checkButtons()[0]!)
    const onlyThePressedOneIsBusy = () => {
      const [pressed, other] = checkButtons()
      expect(within(pressed!).getByRole('progressbar')).toBeTruthy()
      expect(within(other!).queryByRole('progressbar')).toBeNull()
      expect(within(button('Compare again')).queryByRole('progressbar')).toBeNull()
      expect([pressed!.disabled, other!.disabled, button('Compare again').disabled]).toEqual([true, true, true])
    }
    onlyThePressedOneIsBusy()
    check.arrive()
    await waitFor(() => expect(api.count(COMPARE)).toBe(2))
    onlyThePressedOneIsBusy()
    second.arrive()

    expect(await screen.findByText('1 row does not match.')).toBeTruthy()
    expect(api.calls.filter(({ method }) => method === 'POST')).toMatchObject([
      { path: '/api/reconciliation/check', body: { kind: 'REFUND', id: 7 }, csrf: 'token-1' },
    ])
    // The button is gone with the problem, so the heading of the page has the focus.
    expect(checkButtons()).toHaveLength(1)
    await waitFor(() => expect(checkButtons()[0]!.disabled).toBe(false))
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Compare with Stripe' }))
  })

  it('gives the focus back to the button when the check changed nothing', async () => {
    const second = later(comparison([notPaid]))
    open([comparison([notPaid]), second.answer])
    await screen.findByText('1 row does not match.')

    await press(checkButtons()[0]!)
    second.arrive()

    await waitFor(() => expect(document.activeElement).toBe(button('Check with Stripe')))
    expect(button('Check with Stripe').disabled).toBe(false)
  })

  it('is only compared again when just Stripe knows the refund', async () => {
    const unknown = { ...refund, id: null, matches: false, ours: '0.00', difference: '1242.00', ourStatus: 'Not in our records' }
    const api = open([comparison([unknown])])
    await screen.findByText('1 row does not match.')

    fireEvent.click(button('Check with Stripe'))

    await waitFor(() => expect(api.count(COMPARE)).toBe(2))
    expect(api.count(CHECK)).toBe(0)
  })

  it('shows below the row that the check did not work, and can try again', async () => {
    open([comparison([notPaid]), comparison([payment])], [stripeDown, noContent])
    await screen.findByText('1 row does not match.')

    fireEvent.click(button('Check with Stripe'))

    // Everything else stays.
    const problem = await screen.findByRole('alert')
    expect(problem.textContent).toContain(NO_ANSWER)
    expect(document.activeElement).toBe(problem)
    expect(compared()).toHaveLength(3)
    expect(compared()[2]).toBe(problem.textContent)
    expect(result()).toContain('1 row does not match.')

    fireEvent.click(button('Try again'))
    expect(await screen.findByText('Everything matches.')).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('does not say that nothing was changed when only the comparison after the check did not work', async () => {
    const api = open([comparison([notPaid]), stripeDown, comparison([payment])])
    await screen.findByText('1 row does not match.')

    fireEvent.click(button('Check with Stripe'))

    // Only one message, and it is at the row.
    const problem = await screen.findByRole('alert')
    expect(problem.textContent).toBe(
      'The check with Stripe worked, but comparing again did not. Please press Compare again.',
    )
    expect(document.activeElement).toBe(problem)
    expect(compared()[2]).toBe(problem.textContent)

    fireEvent.click(button('Compare again'))
    expect(await screen.findByText('Everything matches.')).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
    expect(api.count(CHECK)).toBe(1)
  })

  it('shows what the server says when nothing was checked before the comparison', async () => {
    open([comparison([{ ...refund, id: null, matches: false }]), stripeDown])
    await screen.findByText('1 row does not match.')

    fireEvent.click(button('Check with Stripe'))

    expect((await screen.findByRole('alert')).textContent).toContain(NO_ANSWER)
  })

  it.each([
    ['two rows of different policies', [{}, { policyId: 2, policyNumber: 'GL-100002' }]],
    ['two rows with different dates', [{}, { date: '2026-12-27T18:03:00Z' }]],
    ['three rows that are equal in everything', [{}, {}, {}]],
  ])('is never mixed up with another one: %s without any id', async (_name, changes: Partial<ComparedRow>[]) => {
    const warnings = vi.spyOn(console, 'error').mockImplementation(() => {})
    const sentBack = { ...notPaid, kind: 'REFUND', id: null, stripeId: null, ourStatus: 'Sent back' } as const
    const rows = changes.map((change) => ({ ...sentBack, ...change }))
    const checked = later(comparison(rows))
    open([comparison(rows), checked.answer, comparison([payment])])
    await screen.findByText(`${rows.length} rows do not match.`)

    await press(checkButtons()[1]!)
    const busy = checkButtons().map((one) => within(one).queryByRole('progressbar') !== null)
    expect(busy).toEqual(rows.map((_row, index) => index === 1))
    checked.arrive()
    await waitFor(() => expect(button('Compare again').disabled).toBe(false))

    fireEvent.click(button('Compare again'))
    expect(await screen.findByText('Everything matches.')).toBeTruthy()
    expect(compared()).toHaveLength(2)
    expect(screen.queryByText('Does not match')).toBeNull()
    expect(warnings).not.toHaveBeenCalled()
  })
})

describe('when Stripe does not answer', () => {
  it('can try the first comparison again', async () => {
    open([stripeDown, comparison([payment])])

    expect((await screen.findByRole('alert')).textContent).toContain(NO_ANSWER)
    expect(result()).toBe('')
    fireEvent.click(button('Try again'))

    expect(await screen.findByText('Everything matches.')).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('keeps the old result with its time', async () => {
    open([comparison([payment]), stripeDown])
    await screen.findByText('Everything matches.')

    fireEvent.click(button('Compare again'))

    expect((await screen.findByRole('alert')).textContent).toContain(NO_ANSWER)
    expect(result()).toBe('Everything matches. Compared on Dec 27, 2026, 12:04 PM PT.')
    expect(compared()).toHaveLength(2)
  })
})

it('shows each row as a block on a phone', async () => {
  screenIs('phone')
  open([comparison([notPaid, refund])])

  const blocks = await screen.findByRole('list', { name: 'All payments and refunds' })
  expect(within(blocks).getAllByRole('listitem').map((block) => block.textContent)).toEqual([
    'PaymentDoes not matchRosewood Bakery, GL-100001Dec 27, 2026, 10:02 AM PT' +
      'Our recordsPaid$35.00StripeNot found at Stripe$0.00Difference-$35.00pi_unknownCheck with Stripe',
    'RefundDemoRosewood Bakery, GL-100001Dec 27, 2026, 10:02 AM PT' +
      'Our recordsRefunded$1,242.00StripeRefunded$1,242.00Difference$0.00re_made_up',
  ])
  expect(screen.queryByRole('table', { name: 'All payments and refunds' })).toBeNull()
})

it('says that there are no payments yet', async () => {
  open([comparison([])])

  expect(await screen.findByText('No payments yet.')).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.queryByText('Everything matches.')).toBeNull()
})

it('is not for a policyholder', async () => {
  const api = fakeApi({ [ME]: [json(200, policyholder)] })
  renderApp('/reconciliation')

  expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeTruthy()
  expect(screen.queryByRole('link', { name: 'Compare with Stripe' })).toBeNull()
  expect(api.calls.map((call) => call.path)).toEqual(['/api/auth/me'])
})
