import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { Policy } from '../policies/policies'
import type { Statement } from '../statement/statement'
import { apiError, broker, fakeApi, json, policyholder, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import {
  activePolicy,
  aPayment,
  aRefund,
  cancelledPolicy,
  correctedPolicy,
  correctedStatement,
  correctedTwice,
  explanationOf,
  payingPolicy,
  statementOf,
  unpaidPolicy,
  unsignedPolicy,
} from '../test/samples'

const EXPLANATION = (id: number) => `GET /api/ledger-entries/${id}/explanation`
const NOTHING: Statement = { lines: [], balance: '0.00' }
const unpaidStatement = statementOf(unpaidPolicy, ['7300.00', '9125.00'])

/** The debrief policy with its two demo payments. */
const rosewood: Policy = {
  ...correctedPolicy,
  payments: [
    aPayment({ id: 1, amount: '3650.00', status: 'SUCCEEDED', completedAt: '2026-01-01T18:00:00Z', cardBrand: 'visa', cardLast4: '4242', demo: true }),
    aPayment({ id: 2, amount: '1000.00', status: 'SUCCEEDED', completedAt: '2026-06-15T18:00:00Z', cardBrand: 'mastercard', cardLast4: '4444', demo: true }),
  ],
}

function open(policy: Policy, statement: Statement, { user = broker, ...routes }: { user?: typeof broker } & Record<string, unknown> = {}) {
  const entries = statement.lines.filter((line) => line.kind === 'ENTRY')
  return fakeApi({
    'GET /api/auth/me': [json(200, user)],
    'GET /api/policies/1': [json(200, policy)],
    'GET /api/policies/1/statement': [json(200, statement)],
    ...Object.fromEntries(entries.map(({ id }) => [EXPLANATION(id), [json(200, explanationOf(statement, id))]])),
    ...(routes as Record<string, Answer[]>),
  })
}

const explain = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const panel = () => within(screen.getByRole('dialog'))
const facts = () =>
  panel()
    .getAllByRole('term')
    .map((term) => `${term.textContent}: ${term.nextElementSibling?.textContent}`)

/** Texts that are nothing but an amount. Formulas and sentences explain themselves. */
function amountsOnPage(): Element[] {
  const texts = document.createTreeWalker(screen.getByRole('main'), NodeFilter.SHOW_TEXT)
  const found: Element[] = []
  while (texts.nextNode()) {
    if (/^-?\$[\d,]+\.\d{2}$/.test(texts.currentNode.textContent?.trim() ?? '')) {
      found.push(texts.currentNode.parentElement!)
    }
  }
  return found
}

describe('every amount on the policy page can be opened', () => {
  const part = { cardBrand: 'visa', cardLast4: '4242', status: 'SUCCEEDED', reason: null } as const
  const refunded: Policy = {
    ...cancelledPolicy,
    refunds: [aRefund({ status: 'SUCCEEDED', completedAt: '2026-12-26T18:06:00Z', parts: [{ ...part, amount: '1242.00' }] })],
  }
  const withCredit: Policy = { ...activePolicy, account: { ...activePolicy.account, credit: '25.00' } }

  it.each([
    ['corrected', rosewood, correctedStatement],
    ['corrected twice', correctedTwice, statementOf(correctedTwice, ['-1000.00', '35.00', '-1000.00', '70.00'])],
    ['unsigned', unsignedPolicy, NOTHING],
    ['unpaid', unpaidPolicy, unpaidStatement],
    ['being paid', payingPolicy, unpaidStatement],
    ['refunded', refunded, NOTHING],
    ['waiting for a refund card', cancelledPolicy, NOTHING],
    ['in credit', withCredit, NOTHING],
  ])('on a policy that is %s, on a laptop and on a phone', async (_name, policy, statement) => {
    for (const phone of [false, true]) {
      vi.stubGlobal('matchMedia', () => ({ matches: phone, addEventListener() {}, removeEventListener() {} }))
      open(policy, statement)
      const { unmount } = renderApp('/policies/1')
      await screen.findByRole('heading', { name: 'History' })
      if (statement.lines.length > 0) {
        await screen.findByRole('table', { name: 'Statement' })
      }

      const amounts = amountsOnPage()
      expect(amounts.length).toBeGreaterThan(2)
      const names = amounts.map((amount) => amount.closest('button')?.getAttribute('aria-label') ?? amount.outerHTML)
      for (const [index, name] of names.entries()) {
        expect(name).toContain(`Explain ${amounts[index]!.textContent}, `)
        // While the panel is open, the next amount opens in the same panel.
        fireEvent.click(amounts[index]!)
        const content = panel()
        await waitFor(() => expect(content.queryByText('Loading')).toBeNull())
        expect(content.queryByText(/not here any more/)).toBeNull()
        expect(content.queryByRole('alert')).toBeNull()
      }
      unmount()
    }
  })
})

describe('the panel', () => {
  it('explains the corrected charge, leads to the original one and its payment, and goes back', async () => {
    open(rosewood, correctedStatement, {
      [EXPLANATION(4)]: [
        json(200, explanationOf(correctedStatement, 4, {
          title: 'Corrected charge: Hired and non-owned auto',
          words: 'You pay for 207 days of Hired and non-owned auto, from Jun 8, 2026 to Jan 1, 2027.',
        })),
      ],
    })
    renderApp('/policies/1')
    await screen.findByRole('table', { name: 'Statement' })
    const amount = within(screen.getByRole('table', { name: 'Statement' })).getByRole('button', {
      name: 'Explain $1,035.00, corrected charge',
    })

    fireEvent.click(amount)

    expect(await screen.findByRole('dialog', { name: 'Corrected charge: Hired and non-owned auto' })).toBeTruthy()
    expect(document.activeElement).toBe(panel().getByRole('heading', { level: 2 }))
    expect(panel().getByText(/^You pay for 207 days/)).toBeTruthy()
    expect(panel().getByText('$1,825.00 x 207 / 365 days')).toBeTruthy()
    await waitFor(() =>
      expect(facts()).toEqual([
        'Amount: $1,035.00',
        'Effective date: Jun 8, 2026The first day that it counts for.',
        'Recorded date: Jul 6, 2026The day it was entered here.',
        'Who: Broker',
        'Why: The car was rented a week earlier.',
        'Replaces: Original charge, $1,000.00Jun 15, 2026',
        'Settled by: Nothing yet',
      ]),
    )

    explain('Original charge, $1,000.00')
    expect(await panel().findByRole('button', { name: 'Corrected charge, $1,035.00' })).toBeTruthy()
    expect(document.activeElement).toBe(panel().getByRole('heading', { level: 2 }))
    explain('Payment, $1,000.00')

    expect(await panel().findByText('Mastercard ending in 4444')).toBeTruthy()
    expect(facts()).toContain('Id at Stripe: pi_made_up')
    expect(panel().getByText(/^Stripe shows another date/, { exact: false })).toBeTruthy()
    expect(panel().getByRole('table', { name: 'What it settled' }).textContent).toContain('Hired and non-owned auto')

    explain('Back')
    expect(await panel().findByRole('button', { name: 'Payment, $1,000.00' })).toBeTruthy()
  })

  it('closes with Escape and gives the focus back to the amount', async () => {
    open(rosewood, correctedStatement, { user: policyholder })
    renderApp('/policies/1')
    const amount = await screen.findByRole('button', { name: 'Explain $35.00, amount due' })
    fireEvent.click(amount)
    const made = await panel().findByRole('table', { name: 'What it is made of' })
    expect(within(made).getAllByRole('row').map((row) => row.textContent)).toEqual([
      'LineAmount',
      'Reversal of the charge: Hired and non-owned autoJul 6, 2026-$1,000.00',
      'Corrected charge: Hired and non-owned autoJul 6, 2026$1,035.00',
      'Together$35.00',
    ])

    fireEvent.keyDown(document.activeElement!, { key: 'Escape' })

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(document.activeElement).toBe(amount)
  })

  it('shows how the yearly price is worked out', async () => {
    open(rosewood, correctedStatement)
    renderApp('/policies/1')
    await screen.findByRole('table', { name: 'Coverage' })

    explain('Explain $3,650.00, yearly price of General liability')
    expect(panel().getByText('$1,000,000.00 / 1,000 x $3.65 x 1.0')).toBeTruthy()
    expect(facts().slice(0, 2)).toEqual(['Yearly sales: $1,000,000.00', 'Kind of business: Shop'])
  })

  it('says why an explanation did not load, and tries again', async () => {
    open(rosewood, correctedStatement, {
      [EXPLANATION(4)]: [
        apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'),
        json(200, explanationOf(correctedStatement, 4)),
      ],
    })
    renderApp('/policies/1')
    await screen.findByRole('table', { name: 'Statement' })

    explain('Explain $1,035.00, corrected charge')
    expect((await panel().findByRole('alert')).textContent).toContain('Something went wrong on our side.')
    explain('Try again')

    expect(await panel().findByText('Why')).toBeTruthy()
  })

  it('shows the yearly price behind a charge, and what a correction changed', async () => {
    const priceFormula = '$600,000.00 / 1,000 x $7.30 x 1.0 = $4,380.00'
    const changes = [{ label: 'Yearly sales', before: '$500,000.00', after: '$600,000.00' }]
    open(rosewood, correctedStatement, {
      [EXPLANATION(1)]: [json(200, explanationOf(correctedStatement, 1, { priceFormula, changes }))],
    })
    renderApp('/policies/1')
    const statement = within(await screen.findByRole('table', { name: 'Statement' }))
    fireEvent.click(statement.getByRole('button', { name: 'Explain $3,650.00, charge' }))

    await waitFor(() => expect(screen.getByRole('dialog').textContent).toContain(`Yearly price: ${priceFormula}`))
    expect(panel().getByText(/times the rate for this kind of business/)).toBeTruthy()
    expect(facts()).toContain('What changed: Yearly sales: $500,000.00 →  changed to $600,000.00')
  })

  it('lets the reason speak for a payment that was sent back', async () => {
    const reason = 'This was already paid. The whole amount was sent back to your card.'
    const sentBack = aPayment({ status: 'CLOSED', completedAt: '2026-12-26T18:04:00Z', cardBrand: 'visa', cardLast4: '4242', reason })
    open({ ...activePolicy, payments: [sentBack] }, NOTHING)
    renderApp('/policies/1')
    const payments = within(await screen.findByRole('table', { name: 'Payments' }))
    fireEvent.click(payments.getByRole('button', { name: 'Explain $9,125.00, payment' }))

    expect(await panel().findByText('Visa ending in 4242')).toBeTruthy()
    expect(panel().getAllByText(reason)).toHaveLength(1)
    expect(panel().queryByText(/No money was taken/)).toBeNull()
  })
})
