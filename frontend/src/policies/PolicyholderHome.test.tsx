import { screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { fakeApi, json, policyholder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { activePolicy, payingPolicy, summaryOf, unpaidPolicy, unsignedPolicy, withdrawnPolicy } from '../test/samples'
import type { Policy } from './policies'

/** Opens the start page of a policyholder with these policies, newest first. */
function openHome(...policies: Policy[]) {
  fakeApi({
    'GET /api/auth/me': [json(200, policyholder)],
    'GET /api/policies': [json(200, policies.map(summaryOf))],
    ...Object.fromEntries(policies.map((policy) => [`GET /api/policies/${policy.id}`, [json(200, policy)]])),
  })
  renderApp('/')
}

describe("the policyholder's start page", () => {
  it('puts signing first, with the total the person is about to agree to', async () => {
    openHome(unsignedPolicy)

    const nextStep = await screen.findByRole('region', { name: 'Read and sign your policy' })
    expect(within(nextStep).getByText('Total per year')).toBeTruthy()
    expect(within(nextStep).getByText('$9,125.00')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sign in DocuSign' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Read the document' })).toBeTruthy()
    expect(screen.queryByText('Amount due')).toBeNull()
  })

  it('shows the amount due, the pay button and which test card to use', async () => {
    openHome(unpaidPolicy)

    expect(await screen.findByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
    const nextStep = screen.getByRole('region', { name: 'Pay to make your policy active' })
    expect(within(nextStep).getByText('Amount due')).toBeTruthy()
    expect(within(nextStep).getByText('$9,125.00')).toBeTruthy()
    expect(nextStep.textContent).toContain(
      'This is a test payment. Use card 4242 4242 4242 4242. To see a declined card, use 4000 0000 0000 0002.',
    )
  })

  it('offers to continue a payment that was started', async () => {
    openHome(payingPolicy)

    expect(await screen.findByRole('button', { name: 'Continue paying' })).toBeTruthy()
    const nextStep = screen.getByRole('region', { name: 'Finish your payment' })
    expect(within(nextStep).getByText('Amount due')).toBeTruthy()
    expect(within(nextStep).getByText('$9,125.00')).toBeTruthy()
  })

  it('shows the same amount in the list and at the top while a payment is under way', async () => {
    openHome(payingPolicy, { ...activePolicy, id: 2, number: 'GL-100002' })

    const nextStep = await screen.findByRole('region', { name: 'Finish your payment' })
    expect(within(nextStep).getByText('$9,125.00')).toBeTruthy()
    const row = screen.getByRole('table', { name: 'All your policies' }).querySelector('tbody tr')
    expect(row?.textContent).toBe('GL-100001Waiting for paymentDec 26, 2026 to Dec 26, 2027$9,125.00')
  })

  it('shows the coverage when there is nothing to do', async () => {
    openHome(activePolicy)

    expect(await screen.findByRole('heading', { name: 'You are covered' })).toBeTruthy()
    expect(screen.getByText('Signed and paid. Your coverage ends on Dec 26, 2027.')).toBeTruthy()
    const coverage = screen.getByRole('table', { name: 'Coverage' })
    expect(within(coverage).getByText('$7,300.00')).toBeTruthy()
    expect(within(coverage).getByText('$1,825.00')).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Pay|Sign/ })).toBeNull()
  })

  it('starts with the policy that needs something, and lists all of them below', async () => {
    openHome(
      { ...withdrawnPolicy, id: 3, number: 'GL-100003' },
      { ...activePolicy, id: 2, number: 'GL-100002' },
      { ...unpaidPolicy, id: 1 },
    )

    expect(await screen.findByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
    const all = screen.getByRole('table', { name: 'All your policies' })
    expect(within(all).getAllByRole('link').map((link) => link.textContent)).toEqual([
      'GL-100003',
      'GL-100002',
      'GL-100001',
    ])
    expect(within(all).queryByText('Customer')).toBeNull()
  })

  it('says who creates a policy when there is none', async () => {
    openHome()

    expect(await screen.findByText(/You have no policies yet. Your broker creates a policy for you./)).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'New policy' })).toBeNull()
  })
})
