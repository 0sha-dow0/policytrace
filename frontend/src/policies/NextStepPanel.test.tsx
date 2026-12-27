import { screen, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { broker, fakeApi, json, policyholder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import {
  aDocument,
  aPayment,
  aRefund,
  cancelledPolicy,
  correctedPolicy,
  correctedStatement,
  correctedTwice,
  refundAfterCorrection,
  refundAfterCorrectionStatement,
} from '../test/samples'
import type { Statement } from '../statement/statement'
import type { Policy } from './policies'

function open(policy: Policy, user = policyholder, statement: Statement = { lines: [], balance: '0.00' }) {
  fakeApi({
    'GET /api/auth/me': [json(200, user)],
    'GET /api/policies/1': [json(200, policy)],
    'GET /api/policies/1/statement': [json(200, statement)],
  })
  renderApp('/policies/1')
}

const panel = (name: string) => screen.findByRole('region', { name })
const openLines = async () =>
  within(await screen.findByRole('list', { name: 'What is open' }))
    .getAllByRole('listitem')
    .map((line) => line.textContent)

const BOTH_CORRECTIONS = [
  'Reversal of the charge: Hired and non-owned auto-$1,000.00',
  'Corrected charge: Hired and non-owned auto$1,035.00',
  'Reversal of the charge: Hired and non-owned auto-$1,035.00',
  'Corrected charge: Hired and non-owned auto$1,070.00',
]

it.each([
  ['broker', broker],
  ['policyholder', policyholder],
])('names every open line to the %s when the latest correction is not all of it', async (_name, user) => {
  open(correctedTwice, user)

  expect(await openLines()).toEqual(BOTH_CORRECTIONS)
  // The sentence, then the lines, then the amount that the server gave.
  const text = (await screen.findByRole('list', { name: 'What is open' })).parentElement?.textContent
  expect(text).toMatch(/^Your Hired and non-owned auto coverage started Jun 1, 2026/)
  expect(text).toMatch(/\$1,070\.00Amount due\$70\.00$/)
})

it('names them as well while the payment page is open and has reserved them', async () => {
  const paying: Policy = {
    ...correctedTwice,
    account: { ...correctedTwice.account, amountDue: '0.00', inProgress: '70.00' },
    openLines: [],
    payments: [aPayment({ amount: '70.00' })],
  }
  const [reversal, rebill] = correctedStatement.lines.slice(-2)
  const lines = [
    ...correctedStatement.lines,
    { ...reversal!, id: 5, amount: '-1035.00' },
    { ...rebill!, id: 6, amount: '1070.00', balance: '70.00' },
  ]
  open(paying, policyholder, { lines, balance: '70.00' })

  expect(await openLines()).toEqual(BOTH_CORRECTIONS)
  expect((await panel('Finish your payment')).textContent).toContain('Amount due$70.00')
})

it('names the fee and the credits of a cancellation that was calculated again', async () => {
  const fee = { id: 9, type: 'EARLY_CANCELLATION_FEE', coverageName: null, amount: '1.00' } as const
  const text = { formula: '10% x $10.00 = $1.00', recordedOn: '2026-07-06' }
  open({
    ...correctedPolicy,
    status: 'CANCELLED',
    cancellation: cancelledPolicy.cancellation,
    account: { ...correctedPolicy.account, amountDue: '36.00' },
    openLines: [...correctedPolicy.openLines, { ...fee, ...text }],
  })

  expect((await openLines()).at(-1)).toBe('Early cancellation fee$1.00')
  expect(screen.getByRole('button', { name: 'Pay $36.00' })).toBeTruthy()
})

it.each([
  ['broker', broker, 'Waiting for the customer to choose a card'],
  ['policyholder', policyholder, 'Choose the card for your refund'],
])('explains to the %s a refund that comes from a correction', async (_name, user, title) => {
  open(refundAfterCorrection, user, refundAfterCorrectionStatement)

  // A reversal of a charge and one of a credit are told apart.
  expect(await openLines()).toEqual([
    'Reversal of the charge: Hired and non-owned auto-$1,000.00',
    'Corrected charge: Hired and non-owned auto$985.00',
    'Reversal of the credit: Hired and non-owned auto$950.00',
    'Credit for unused days: Hired and non-owned auto-$950.00',
  ])
  expect((await panel(title)).textContent).toMatch(/^Your Hired and non-owned auto coverage started Jun 18, 2026.*Refund\$15\.00/)
})

it('keeps one simple correction short', async () => {
  open(correctedPolicy)

  await panel('Pay the difference')
  expect(screen.queryByRole('list', { name: 'What is open' })).toBeNull()
})

it('lets the customer pay while another coverage waits for a signature', async () => {
  const toSign = { ...aDocument(), id: 12, type: 'ENDORSEMENT', coverageName: 'Liquor liability' }
  open({ ...correctedPolicy, documents: [toSign, ...correctedPolicy.documents] })

  const next = within(await panel('Sign your added coverage, and pay what is due'))
  expect(next.getByRole('button', { name: 'Sign in DocuSign' })).toBeTruthy()
  expect(next.getByRole('button', { name: 'Pay $35.00' })).toBeTruthy()
})

it.each([
  ['there is still a credit', '1242.00', 'The refund did not go through'],
  ['a later charge used the credit up', '0.00', 'This policy was cancelled'],
])('says that a failed refund can be sent again only while %s', async (_name, credit, title) => {
  const failed = aRefund({
    status: 'FAILED',
    completedAt: '2026-12-26T18:06:00Z',
    parts: [{ cardBrand: 'visa', cardLast4: '4242', amount: '1242.00', status: 'FAILED', reason: 'Card closed.' }],
  })
  open({ ...cancelledPolicy, refunds: [failed], account: { ...cancelledPolicy.account, credit } })

  const next = await panel(title)
  expect(next.textContent?.includes('It can be sent again.')).toBe(credit !== '0.00')
})

it('tells the customer of a cancelled policy that a tiny amount needs nothing from them', async () => {
  const account = { amountDue: '0.13', credit: '0.00', inProgress: '0.00', tooSmallToPay: true }
  open({ ...cancelledPolicy, refunds: [], account })

  expect(
    await screen.findByText('$0.13 due. This is too small to pay by card, so there is nothing you need to do.'),
  ).toBeTruthy()
  expect(screen.queryByRole('button', { name: /Pay/ })).toBeNull()
})
