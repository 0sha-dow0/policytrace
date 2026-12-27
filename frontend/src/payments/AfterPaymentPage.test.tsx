import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Policy } from '../policies/policies'
import { apiError, broker, fakeApi, json, policyholder, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import {
  activePolicy,
  aPaymentCheck,
  declinedCard,
  payingPolicy,
  unpaidPolicy,
  withdrawnPolicy,
} from '../test/samples'

const ME = 'GET /api/auth/me'
const POLICY = 'GET /api/policies/1'
const PAYMENT = 'GET /api/payments/21'

const title = (name: string) => screen.findByRole('heading', { name, level: 1 })
const result = () => screen.getAllByRole('status').map((one) => one.textContent).join('')

const paid = aPaymentCheck({
  status: 'SUCCEEDED',
  policyStatus: 'ACTIVE',
  completedAt: '2026-12-26T18:03:00Z',
  cardBrand: 'visa',
  cardLast4: '4242',
})
const pageOpen = aPaymentCheck({ url: 'https://checkout.stripe.com/c/pay/1' })
/** Stripe has closed its page, but has not confirmed anything yet. */
const unconfirmed = aPaymentCheck({ url: null })

function comeBack(payment: Answer[], policy: Policy, user = policyholder) {
  const api = fakeApi({ [ME]: [json(200, user)], [PAYMENT]: payment, [POLICY]: [json(200, policy)] })
  return { api, ...renderApp('/payments/21') }
}

describe('coming back from Stripe', () => {
  it('shows a payment that went through, and that the policy is active', async () => {
    comeBack([json(200, paid)], activePolicy)

    await title('Payment received')
    expect(result()).toContain('$9,125.00 was paid with Visa ending in 4242. Stripe confirmed it.')
    expect(await screen.findByRole('heading', { name: 'You are covered' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Pay|paying/ })).toBeNull()
  })

  it('offers to continue when the person came back without paying', async () => {
    const { api } = comeBack([json(200, pageOpen)], payingPolicy)

    await title('The payment is not complete')
    expect(result()).toContain('Nothing was charged.')
    expect(await screen.findByRole('button', { name: 'Continue paying' })).toBeTruthy()
    expect(api.count(PAYMENT)).toBe(1)
  })

  it('shows why a card was declined and a way to try again', async () => {
    comeBack([json(200, pageOpen)], { ...payingPolicy, payments: [declinedCard, ...payingPolicy.payments] })

    await title('The payment did not go through')
    expect(result()).toContain('Your card was declined. Nothing was charged. Try again, or use another card.')
    expect(screen.getByRole('button', { name: 'Continue paying' })).toBeTruthy()
  })

  it('shows the reason of a payment that failed and offers a new one', async () => {
    const reason = 'Stripe did not answer when the page was opened.'
    comeBack([json(200, aPaymentCheck({ status: 'FAILED', reason }))], unpaidPolicy)

    await title('The payment did not go through')
    expect(result()).toContain(reason)
    expect(await screen.findByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
  })

  it('explains a payment that was sent back in the words of the server', async () => {
    const reason = 'You paid twice. We sent the second payment back to your card.'
    comeBack([json(200, aPaymentCheck({ status: 'CLOSED', policyStatus: 'ACTIVE', reason }))], activePolicy)

    await title('This payment was closed')
    expect(result()).toContain(reason)
    expect(await screen.findByRole('heading', { name: 'You are covered' })).toBeTruthy()
  })

  it('explains a page that was closed before anything was paid, and offers a new payment', async () => {
    comeBack([json(200, aPaymentCheck({ status: 'CLOSED' }))], unpaidPolicy)

    await title('This payment was closed')
    expect(result()).toContain('The payment page for $9,125.00 was closed before anything was paid.')
    expect(await screen.findByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
  })

  it('does not ask for money for a policy that was withdrawn', async () => {
    comeBack([json(200, aPaymentCheck({ status: 'CLOSED', policyStatus: 'WITHDRAWN' }))], withdrawnPolicy)

    expect(await screen.findByRole('heading', { name: 'This policy was withdrawn' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Pay|paying/ })).toBeNull()
  })

  it('offers to try again when Stripe cannot be asked', async () => {
    const message = 'Stripe did not answer. Nothing was changed. Please try again.'
    comeBack([apiError(502, 'STRIPE_UNAVAILABLE', message), json(200, paid)], activePolicy)

    await title('We could not check the payment')
    expect(result()).toContain('you do not need to pay again')
    expect(screen.getByRole('alert').textContent).toContain(message)
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

    await title('Payment received')
  })

  it('shows nothing of a payment that belongs to someone else', async () => {
    comeBack([apiError(404, 'NOT_FOUND', 'We could not find this.')], activePolicy)

    await title('Payment not found')
  })

  it.each([
    ['', payingPolicy],
    [', also after a declined card', { ...payingPolicy, payments: [declinedCard, ...payingPolicy.payments] }],
  ])('tells a broker that the customer has not finished%s', async (_name, policy) => {
    // A broker never gets the address of the page, whether it is open or not.
    const { api } = comeBack([json(200, unconfirmed)], policy, broker)

    await title('The customer has not finished paying')
    expect(result()).toContain('They have started a payment of $9,125.00. Nothing was charged so far.')
    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to pay' })).toBeTruthy()
    expect(screen.getByRole('main').textContent).not.toMatch(/Stripe|You came back|Try again/)
    expect(screen.queryByRole('button', { name: /Pay|paying|Check/ })).toBeNull()
    expect(api.count(PAYMENT)).toBe(1)
  })
})

describe('while Stripe has not confirmed the payment', () => {
  const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms))
  const heading = () => screen.getByRole('heading', { level: 1 }).textContent

  beforeEach(() => {
    vi.useFakeTimers()
  })

  it('asks again every 3 seconds until it is confirmed', async () => {
    const waiting = json(200, unconfirmed)
    const { api } = comeBack([waiting, waiting, json(200, paid)], activePolicy)

    await pass(100)
    expect(heading()).toBe('Waiting for Stripe')
    expect(screen.queryByRole('button', { name: /Pay|paying/ })).toBeNull()
    await pass(3_000)
    expect(api.count(PAYMENT)).toBe(2)
    await pass(3_000)
    expect(heading()).toBe('Payment received')

    await pass(60_000)
    expect(api.count(PAYMENT)).toBe(3)
  })

  it('keeps asking when Stripe does not answer in between', async () => {
    const noAnswer = apiError(502, 'STRIPE_UNAVAILABLE', 'Stripe did not answer.')
    comeBack([json(200, unconfirmed), noAnswer, json(200, paid)], activePolicy)

    await pass(3_100)
    expect(heading()).toBe('Waiting for Stripe')
    await pass(3_000)

    expect(heading()).toBe('Payment received')
  })

  it('stops after a minute, explains what happens next, and can check again', async () => {
    const answers = [json(200, unconfirmed)]
    const { api } = comeBack(answers, payingPolicy)

    await pass(59_000)
    expect(heading()).toBe('Waiting for Stripe')
    await pass(2_000)
    expect(heading()).toBe('Stripe needs more time')
    expect(result()).toContain('You do not need to pay again or keep this page open.')
    expect(screen.getByRole('link', { name: 'Go to the policy' }).getAttribute('href')).toBe('/policies/1')
    const asked = api.count(PAYMENT)
    expect(asked).toBeGreaterThan(15)
    await pass(60_000)
    expect(api.count(PAYMENT)).toBe(asked)

    answers[0] = json(200, paid)
    fireEvent.click(screen.getByRole('button', { name: 'Check again' }))
    await pass(100)
    expect(heading()).toBe('Payment received')
  })
})

it('shows the new state on the start page without a reload', async () => {
  const { router } = comeBack([json(200, paid)], activePolicy)
  await title('Payment received')
  fireEvent.click(await screen.findByRole('link', { name: 'See policy GL-100001' }))

  expect(await screen.findByRole('heading', { name: 'Policy GL-100001' })).toBeTruthy()
  await waitFor(() => expect(router.state.location.pathname).toBe('/policies/1'))
  expect(screen.getByText('Active', { selector: '.MuiChip-label' })).toBeTruthy()
})
