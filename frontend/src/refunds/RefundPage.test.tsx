import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { apiError, broker, fakeApi, json, policyholder, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import {
  aRefund,
  cancelledPolicy,
  refundAfterCorrection,
  refundAfterCorrectionStatement,
} from '../test/samples'
import type { RefundCard, RefundCards, RefundPart } from './refunds'

const REFUND = 'GET /api/refunds/1'
const CARDS = 'GET /api/refunds/1/cards'
const CONFIRM = 'POST /api/refunds/1/confirm'
const RETRY = 'POST /api/refunds/1/retry'

const visa: RefundCard = { cardId: 'a1', brand: 'visa', last4: '4242', canTake: '3650.00', possible: true, reason: null }
const mastercard: RefundCard = { ...visa, cardId: 'b2', brand: 'mastercard', last4: '4444', canTake: '1825.00' }
const tooSmall: RefundCard = {
  ...mastercard,
  canTake: '1000.00',
  possible: false,
  reason: 'Only $1,000.00 was paid with this card.',
}
const choices = (cards: RefundCard[], split: RefundCards['split'] = null): Answer =>
  json(200, { refundId: 1, amount: '1242.00', cards, split } satisfies RefundCards)

const part = (changes: Partial<RefundPart> = {}): RefundPart => ({
  cardBrand: 'visa',
  cardLast4: '4242',
  amount: '1242.00',
  status: 'SUCCEEDED',
  reason: null,
  ...changes,
})
const done = aRefund({ status: 'SUCCEEDED', completedAt: '2026-12-26T18:06:00Z', parts: [part()] })

const button = (name: string) => screen.getByRole<HTMLButtonElement>('button', { name })

function openRefund(user: typeof broker, routes: Record<string, Answer[]>) {
  const api = fakeApi({
    'GET /api/auth/me': [json(200, user)],
    'GET /api/policies/1': [json(200, cancelledPolicy)],
    ...routes,
  })
  const { queryClient } = renderApp('/refunds/1')
  return { ...api, queryClient }
}

describe('choosing a card', () => {
  it('has the only card already chosen, and shows the result after confirming', async () => {
    const api = openRefund(policyholder, {
      [REFUND]: [json(200, aRefund()), json(200, done)],
      [CARDS]: [choices([visa])],
      [CONFIRM]: [json(200, done)],
    })

    expect((await screen.findByLabelText<HTMLInputElement>(/Visa ending in 4242/)).checked).toBe(true)
    fireEvent.click(button('Refund $1,242.00'))

    expect(await screen.findByRole('heading', { name: 'The refund is complete' })).toBeTruthy()
    expect(screen.getByRole('table', { name: 'Where it goes' }).textContent).toContain(
      'Visa ending in 4242Refunded$1,242.00',
    )
    const sent = api.calls.find((call) => call.path.endsWith('/confirm'))
    expect(sent?.body).toEqual({ cardId: 'a1' })
    expect(sent?.idempotencyKey).toBeTruthy()
  })

  it('lets the person choose between two cards that are both possible', async () => {
    const api = openRefund(policyholder, {
      [REFUND]: [json(200, aRefund())],
      [CARDS]: [choices([visa, mastercard])],
      [CONFIRM]: [json(200, done)],
    })

    const card = await screen.findByLabelText(/Mastercard ending in 4444/)
    expect(button('Refund $1,242.00').disabled).toBe(true)
    fireEvent.click(card)
    fireEvent.click(button('Refund $1,242.00'))

    await waitFor(() => expect(api.count(CONFIRM)).toBe(1))
    expect(api.calls.find((call) => call.path.endsWith('/confirm'))?.body).toEqual({ cardId: 'b2' })
  })

  it('greys out a card that cannot take the refund, with the reason', async () => {
    openRefund(policyholder, { [REFUND]: [json(200, aRefund())], [CARDS]: [choices([visa, tooSmall])] })

    const card = await screen.findByLabelText<HTMLInputElement>(/Mastercard ending in 4444/)
    expect(card.disabled).toBe(true)
    expect(screen.getByText('Only $1,000.00 was paid with this card.')).toBeTruthy()
  })

  it('shows the split before confirming when no single card can take it all', async () => {
    const split = [
      { brand: 'mastercard', last4: '4444', amount: '1000.00' },
      { brand: 'visa', last4: '4242', amount: '242.00' },
    ]
    const api = openRefund(policyholder, {
      [REFUND]: [json(200, aRefund())],
      [CARDS]: [choices([tooSmall, { ...tooSmall, cardId: 'c3', brand: 'visa', last4: '4242' }], split)],
      [CONFIRM]: [json(200, done)],
    })

    const table = await screen.findByRole('table', { name: 'How it is divided' })
    expect(within(table).getAllByRole('row').map((row) => row.textContent)).toEqual([
      'CardAmount',
      'Mastercard ending in 4444$1,000.00',
      'Visa ending in 4242$242.00',
      'Refund$1,242.00',
    ])
    fireEvent.click(button('Refund $1,242.00'))

    await waitFor(() => expect(api.count(CONFIRM)).toBe(1))
    expect(api.calls.find((call) => call.path.endsWith('/confirm'))?.body).toEqual({ split: true })
  })

  it('says why it did not work, and shows how the refund stands now', async () => {
    const message = 'The amount of this refund has changed.'
    openRefund(policyholder, {
      [REFUND]: [json(200, aRefund()), json(200, aRefund({ status: 'CLOSED' }))],
      [CARDS]: [choices([visa])],
      [CONFIRM]: [apiError(409, 'NOT_POSSIBLE_NOW', message)],
    })
    await screen.findByLabelText(/Visa/)

    fireEvent.click(button('Refund $1,242.00'))

    expect(await screen.findByRole('heading', { name: 'This refund was replaced' })).toBeTruthy()
  })

  it('keeps the reason from the policy page above the cards, without asking for it again', async () => {
    const api = fakeApi({
      'GET /api/auth/me': [json(200, policyholder)],
      'GET /api/policies/1': [json(200, refundAfterCorrection)],
      'GET /api/policies/1/statement': [json(200, refundAfterCorrectionStatement)],
      'GET /api/refunds/2': [json(200, refundAfterCorrection.refunds[0])],
      'GET /api/refunds/2/cards': [choices([visa])],
    })
    renderApp('/policies/1')
    await screen.findByRole('list', { name: 'What is open' })
    const asked = api.count('GET /api/policies/1/statement')

    fireEvent.click(screen.getByRole('link', { name: 'Choose a card' }))

    await screen.findByLabelText(/Visa ending in 4242/)
    expect(screen.getByText(/That is 3 fewer days: \$15\.00 less\.$/)).toBeTruthy()
    expect(within(screen.getByRole('list', { name: 'What is open' })).getAllByRole('listitem')).toHaveLength(4)
    expect(api.count('GET /api/policies/1/statement')).toBe(asked)
  })

  it('is not for the broker', async () => {
    const api = openRefund(broker, { [REFUND]: [json(200, aRefund())] })

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to choose a card' })).toBeTruthy()
    expect(api.count(CARDS)).toBe(0)
  })
})

it.each([
  ['broker', broker],
  ['policyholder', policyholder],
])('lets the %s send a failed part again', async (_name, user) => {
  const failed = part({ amount: '242.00', status: 'FAILED', reason: 'The card is closed.' })
  const other = part({ cardBrand: 'mastercard', cardLast4: '4444', amount: '1000.00' })
  const api = openRefund(user, {
    [REFUND]: [json(200, aRefund({ status: 'PROCESSING', parts: [other, failed] })), json(200, done)],
    [RETRY]: [json(200, done)],
  })

  expect(await screen.findByRole('heading', { name: 'A part of the refund did not go through' })).toBeTruthy()
  const parts = within(screen.getByRole('table', { name: 'Where it goes' }))
  expect(parts.getAllByRole('row').map((row) => row.textContent)).toEqual([
    'CardAmount',
    'Mastercard ending in 4444Refunded$1,000.00',
    'Visa ending in 4242Failed. The card is closed.$242.00',
    'Refund$1,242.00',
  ])
  fireEvent.click(button('Send the failed part again'))

  expect(await screen.findByRole('heading', { name: 'The refund is complete' })).toBeTruthy()
  expect(api.count(RETRY)).toBe(1)
})

it.each([
  ['there is still a credit', '1242.00', 1],
  ['a later charge used the credit up', '0.00', 0],
])('offers to send a failed refund again only while %s', async (_name, credit, buttons) => {
  const failed = aRefund({ status: 'FAILED', parts: [part({ status: 'FAILED', reason: 'The card is closed.' })] })
  const policy = { ...cancelledPolicy, refunds: [failed], account: { ...cancelledPolicy.account, credit } }
  const api = openRefund(policyholder, {
    [REFUND]: [json(200, failed)],
    'GET /api/policies/1': [json(200, policy)],
  })

  await screen.findByRole('heading', { name: 'The refund did not go through' })
  await waitFor(() => expect(api.queryClient.getQueryData(['policies', 'policy', 1])).toBeTruthy())
  await waitFor(() => expect(api.queryClient.isFetching()).toBe(0))
  expect(screen.queryAllByRole('button', { name: 'Send the failed part again' })).toHaveLength(buttons)
  expect(screen.queryAllByText(/It can be sent again/)).toHaveLength(buttons)
})

it('shows someone else nothing', async () => {
  openRefund(policyholder, { [REFUND]: [apiError(404, 'NOT_FOUND', 'We could not find this.')] })

  expect(await screen.findByRole('heading', { name: 'Refund not found' })).toBeTruthy()
})
