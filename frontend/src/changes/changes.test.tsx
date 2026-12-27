import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { apiError, broker, fakeApi, json, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import {
  aDocument,
  aRefund,
  cancelledPolicy,
  correctedPolicy,
  correctedStatement,
  correctionSentence,
  diner,
} from '../test/samples'
import type { Policy } from '../policies/policies'
import type { AddedCoveragePreview, CancellationPreview, CorrectionPreview } from './previews'

const POLICY = 'GET /api/policies/1'
const STATEMENT = 'GET /api/policies/1/statement'

const press = (name: string | RegExp) => fireEvent.click(screen.getByRole('button', { name }))
const dialog = () => within(screen.getByRole('dialog'))
const type = (label: string, value: string) =>
  fireEvent.change(dialog().getByLabelText(label), { target: { value } })
const confirmButton = (name: string) => dialog().getByRole<HTMLButtonElement>('button', { name })
/** The preview has arrived, so there is something to confirm. */
const confirmWith = async (name: string) => {
  await waitFor(() => expect(confirmButton(name).disabled).toBe(false))
  fireEvent.click(confirmButton(name))
}
const rowsOf = (name: string) =>
  within(dialog().getByRole('table', { name }))
    .getAllByRole('row')
    .map((row) => row.textContent)

async function openPolicy(routes: Record<string, Answer[]>) {
  const api = fakeApi({ 'GET /api/auth/me': [json(200, broker)], ...routes })
  renderApp('/policies/1')
  await screen.findByRole('heading', { name: 'Coverage' })
  return api
}

/** The debrief policy before its date is corrected. */
const paidPolicy: Policy = {
  ...correctedPolicy,
  version: 5,
  account: { amountDue: '0.00', credit: '0.00', inProgress: '0.00', tooSmallToPay: false },
  coverages: correctedPolicy.coverages.map((coverage) =>
    coverage.code === 'HIRED_AUTO' ? { ...coverage, effectiveDate: '2026-06-15' } : coverage,
  ),
  openLines: [],
  corrections: [],
}

const correction: CorrectionPreview = {
  coverageName: 'Hired and non-owned auto',
  oldCharge: '1000.00',
  oldFormula: '$1,825.00 x 200 / 365 days = $1,000.00',
  newCharge: '1035.00',
  newFormula: '$1,825.00 x 207 / 365 days = $1,035.00',
  openBefore: '0.00',
  difference: '35.00',
  cancellationCreditChange: '0.00',
  cancellationFeeChange: '0.00',
  amountDueAfter: '35.00',
  creditAfter: '0.00',
  sentence: correctionSentence,
  basePriceFormula: null,
}

describe('correcting a date', () => {
  const PREVIEW = 'POST /api/coverages/32/corrections/preview'
  const CORRECT = 'POST /api/coverages/32/corrections'

  it('shows old, new and difference, then the page shows the correction without a reload', async () => {
    const api = await openPolicy({
      [POLICY]: [json(200, paidPolicy), json(200, correctedPolicy)],
      [STATEMENT]: [json(200, { lines: correctedStatement.lines.slice(0, 4), balance: '0.00' }), json(200, correctedStatement)],
      [PREVIEW]: [json(200, correction)],
      [CORRECT]: [json(200, correctedPolicy)],
    })

    press('Correct date of Hired and non-owned auto')
    expect(document.activeElement).toBe(dialog().getByLabelText('Right start date'))
    expect(confirmButton('Correct date').disabled).toBe(true)
    type('Right start date', '2026-06-08')
    // A day picked in the calendar: the next thing to do is the reason.
    expect(document.activeElement).toBe(dialog().getByLabelText('Reason'))
    type('Reason', 'The car was rented a week earlier.')
    await waitFor(() => expect(confirmButton('Correct date').disabled).toBe(false))
    expect(rowsOf('What changes')).toEqual([
      'Hired and non-owned autoAmount',
      'Charged now$1,825.00 x 200 / 365 days = $1,000.00$1,000.00',
      'Corrected charge$1,825.00 x 207 / 365 days = $1,035.00$1,035.00',
      'Difference$35.00',
    ])
    expect(dialog().getByText('Due afterwards').parentElement?.textContent).toBe('Due afterwards$35.00')
    expect(screen.getByRole('dialog').textContent).toContain(correctionSentence)
    expect(dialog().queryByRole('table', { name: 'What is open afterwards' })).toBeNull()
    await confirmWith('Correct date')

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to pay' })).toBeTruthy()
    expect(screen.getByText(correctionSentence)).toBeTruthy()
    expect(await screen.findByText('Corrected charge')).toBeTruthy()
    expect(screen.getByRole('region', { name: 'Coverage' }).textContent).toContain('from Jun 8, 2026')
    const sent = api.calls.find((call) => call.path.endsWith('/corrections'))
    expect(sent?.body).toEqual({
      version: 5,
      effectiveDate: '2026-06-08',
      reason: 'The car was rented a week earlier.',
    })
    expect(sent?.idempotencyKey).toBeTruthy()
    // A preview changes nothing, so it needs no key.
    expect(api.calls.find((call) => call.path.endsWith('/preview'))?.body).toEqual({ effectiveDate: '2026-06-08' })
  })

  it('adds up everything that is open afterwards when this correction is not all of it', async () => {
    const more: Partial<CorrectionPreview> = {
      openBefore: '35.00',
      cancellationCreditChange: '-10.00',
      cancellationFeeChange: '1.00',
      amountDueAfter: '61.00',
    }
    await openPolicy({ [POLICY]: [json(200, paidPolicy)], [PREVIEW]: [json(200, { ...correction, ...more })] })

    press('Correct date of Hired and non-owned auto')
    type('Right start date', '2026-06-08')
    await waitFor(() => expect(confirmButton('Correct date').disabled).toBe(false))

    expect(rowsOf('What is open afterwards')).toEqual([
      'PartAmount',
      'Open before this correction$35.00',
      'This correction$35.00',
      'Change of the cancellation credit-$10.00',
      'Change of the cancellation fee$1.00',
    ])
    expect(dialog().getByText('Due afterwards').parentElement?.textContent).toBe('Due afterwards$61.00')
  })

  it('shows at the input that a date is not possible, and lets nobody confirm it', async () => {
    const message = 'Choose a day of the policy.'
    await openPolicy({
      [POLICY]: [json(200, paidPolicy)],
      [PREVIEW]: [apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', { effectiveDate: message })],
    })

    press('Correct date of Hired and non-owned auto')
    type('Right start date', '2028-01-01')

    expect(await dialog().findByText(message)).toBeTruthy()
    expect(dialog().getByLabelText('Right start date').getAttribute('aria-invalid')).toBe('true')
    expect(confirmButton('Correct date').disabled).toBe(true)
  })

  it('says so when a refund is being sent right now', async () => {
    const message = 'A refund is being sent right now. Please try again when it has finished.'
    await openPolicy({
      [POLICY]: [json(200, paidPolicy)],
      [PREVIEW]: [json(200, correction)],
      [CORRECT]: [apiError(409, 'NOT_POSSIBLE_NOW', message)],
    })

    press('Correct date of Hired and non-owned auto')
    type('Right start date', '2026-06-08')
    await confirmWith('Correct date')

    expect((await dialog().findByRole('alert')).textContent).toBe(message)
  })

  it('is possible for the coverages that the server names, and never for the main one', async () => {
    await openPolicy({ [POLICY]: [json(200, paidPolicy)] })

    expect(screen.getAllByRole('button', { name: /^Correct date/ })).toHaveLength(1)
  })
})

describe('adding coverage', () => {
  const PREVIEW = 'POST /api/policies/1/coverages/preview'
  const ADD = 'POST /api/policies/1/coverages'
  const unsigned: Policy = {
    ...paidPolicy,
    version: 6,
    coverages: [
      ...paidPolicy.coverages,
      {
        id: 33,
        code: 'LIQUOR_LIABILITY',
        name: 'Liquor liability',
        annualPrice: '1200.00',
        status: 'AWAITING_SIGNATURE',
        effectiveDate: '2026-06-15',
        canCorrectDate: false,
        documentId: 12,
      },
    ],
    documents: [
      { ...aDocument(), id: 12, type: 'ENDORSEMENT', title: 'Added coverage', coverageName: 'Liquor liability' },
      ...paidPolicy.documents,
    ],
  }
  const preview: AddedCoveragePreview = {
    code: 'LIQUOR_LIABILITY',
    name: 'Liquor liability',
    annualPrice: '1200.00',
    effectiveDate: '2026-06-15',
    charge: '657.53',
    formula: '$1,200.00 x 200 / 365 days = $657.53',
    amountDueAfter: '657.53',
    creditAfter: '0.00',
  }

  it('offers what is missing, shows the charge, and then waits for the signature', async () => {
    const api = await openPolicy({
      [POLICY]: [json(200, paidPolicy), json(200, unsigned)],
      [PREVIEW]: [json(200, preview)],
      [ADD]: [json(201, unsigned)],
    })

    press('Add coverage')
    // Hired auto is already on the policy, so there is one choice and it is made.
    expect(dialog().getAllByRole('radio')).toHaveLength(1)
    type('Start date', '2026-06-15')
    await waitFor(() => expect(confirmButton('Add coverage').disabled).toBe(false))
    expect(rowsOf('What changes')).toEqual([
      'CoverageAmount',
      'New: Liquor liability$1,200.00 x 200 / 365 days = $657.53$657.53',
    ])
    await confirmWith('Add coverage')

    expect(
      await screen.findByRole('heading', { name: 'Waiting for the customer to sign the added coverage' }),
    ).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Withdraw coverage of Liquor liability' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Record a paper signature' })).toBeTruthy()
    const sent = api.calls.find((call) => call.path.endsWith('/1/coverages'))
    expect(sent?.body).toEqual({ version: 5, code: 'LIQUOR_LIABILITY', effectiveDate: '2026-06-15' })
  })

  it('withdraws added coverage that is not signed yet', async () => {
    const api = await openPolicy({
      [POLICY]: [json(200, unsigned), json(200, paidPolicy)],
      'POST /api/coverages/33/withdraw': [json(200, paidPolicy)],
    })

    press('Withdraw coverage of Liquor liability')
    type('Reason', 'Not needed.')
    fireEvent.click(confirmButton('Withdraw coverage'))

    expect(await screen.findByRole('heading', { name: 'This policy is active' })).toBeTruthy()
    expect(api.calls.find((call) => call.path.endsWith('/withdraw'))?.body).toEqual({
      version: 6,
      reason: 'Not needed.',
    })
  })
})

describe('correcting the price inputs', () => {
  const PREVIEW = 'POST /api/policies/1/price-corrections/preview'
  const CORRECT = 'POST /api/policies/1/price-corrections'

  it('starts with what this policy was priced with, and sends all three inputs', async () => {
    const price: CorrectionPreview = {
      ...correction,
      coverageName: 'General liability',
      basePriceFormula: '$1,200,000.00 / 1,000 x $3.65 x 1.0 = $4,380.00',
    }
    const api = await openPolicy({
      [POLICY]: [json(200, paidPolicy)],
      [PREVIEW]: [json(200, price)],
      [CORRECT]: [json(200, correctedPolicy)],
    })

    press('Correct sales, type or limit')
    expect(dialog().getByLabelText<HTMLInputElement>('Yearly sales').value).toBe('1,000,000.00')
    expect(dialog().getByLabelText<HTMLInputElement>('Shop').checked).toBe(true)
    expect(dialog().getByLabelText<HTMLInputElement>('$1,000,000').checked).toBe(true)
    // The customer's record can differ, so nobody asks for it.
    expect(api.count('GET /api/customers')).toBe(0)
    type('Yearly sales', '1,200,000')
    type('Reason', 'Sales were too low.')
    await waitFor(() => expect(confirmButton('Correct price').disabled).toBe(false))
    expect(screen.getByRole('dialog').textContent).toContain(price.basePriceFormula)
    await confirmWith('Correct price')

    await waitFor(() => expect(api.count(CORRECT)).toBe(1))
    expect(api.calls.find((call) => call.path.endsWith('/price-corrections'))?.body).toEqual({
      version: 5,
      annualSales: '1200000.00',
      businessType: 'SHOP',
      limit: 'ONE_MILLION',
      reason: 'Sales were too low.',
    })
  })

  it('says that text is not an amount, and asks the server nothing', async () => {
    const api = await openPolicy({ [POLICY]: [json(200, paidPolicy)] })

    press('Correct sales, type or limit')
    type('Yearly sales', 'a lot')

    expect(dialog().getByText('Enter an amount in dollars, for example 500,000.')).toBeTruthy()
    expect(confirmButton('Correct price').disabled).toBe(true)
    expect(api.count(PREVIEW)).toBe(0)
  })
})

describe('correcting the customer', () => {
  const CORRECT = 'POST /api/customers/2/corrections'

  it('changes the name on the page', async () => {
    const renamed = { ...paidPolicy, customer: { ...paidPolicy.customer, businessName: 'Maple Avenue Diner' } }
    const api = await openPolicy({
      [POLICY]: [json(200, paidPolicy), json(200, renamed)],
      [CORRECT]: [json(200, { ...diner, businessName: 'Maple Avenue Diner' })],
    })

    press('Correct customer')
    type('Business name', 'Maple Avenue Diner')
    type('Reason', 'Typing mistake.')
    await confirmWith('Correct customer')

    expect(await screen.findByText('General liability for Maple Avenue Diner')).toBeTruthy()
    expect(api.calls.find((call) => call.path.endsWith('/corrections'))?.body).toEqual({
      businessName: 'Maple Avenue Diner',
      contactEmail: 'owner@maplestreet.example',
      reason: 'Typing mistake.',
    })
  })

  it('shows at the input that an email is taken', async () => {
    const message = 'This email already has a login.'
    await openPolicy({
      [POLICY]: [json(200, paidPolicy)],
      [CORRECT]: [apiError(409, 'EMAIL_TAKEN', message, { contactEmail: message })],
    })

    press('Correct customer')
    type('Contact email', 'owner@rosewoodbakery.example')
    await confirmWith('Correct customer')

    expect(await dialog().findByText(message)).toBeTruthy()
    expect(document.activeElement).toBe(dialog().getByLabelText('Contact email'))
  })
})

describe('cancelling', () => {
  const PREVIEW = 'POST /api/policies/1/cancellation/preview'
  const CANCEL = 'POST /api/policies/1/cancellation'
  const preview: CancellationPreview = {
    cancelledOn: '2026-10-01',
    cancelledBy: 'CUSTOMER',
    credits: [
      { coverageName: 'General liability', amount: '-920.00', formula: '$3,650.00 x 92 / 365 days = $920.00' },
      { coverageName: 'Hired and non-owned auto', amount: '-460.00', formula: '$1,825.00 x 92 / 365 days = $460.00' },
    ],
    fee: { amount: '138.00', formula: '10% x $1,380.00 = $138.00' },
    unpaid: '0.00',
    result: 'REFUND',
    amount: '1242.00',
  }

  it('shows credits, fee and refund, then who asked, from when and what goes back', async () => {
    const api = await openPolicy({
      [POLICY]: [json(200, paidPolicy), json(200, cancelledPolicy)],
      [PREVIEW]: [json(200, preview)],
      [CANCEL]: [json(200, cancelledPolicy)],
    })

    press('Cancel policy')
    expect(confirmButton('Cancel policy').disabled).toBe(true)
    expect(screen.getByRole('dialog').textContent).toContain(
      '10% of the credit for coverage that has already started.',
    )
    fireEvent.click(dialog().getByLabelText('The customer'))
    type('Cancelled from', '2026-10-01')
    type('Reason', 'Business closed.')
    await waitFor(() => expect(confirmButton('Cancel policy').disabled).toBe(false))
    expect(rowsOf('What changes')).toEqual([
      'LineAmount',
      'Unused days: General liability$3,650.00 x 92 / 365 days = $920.00-$920.00',
      'Unused days: Hired and non-owned auto$1,825.00 x 92 / 365 days = $460.00-$460.00',
      'Early cancellation fee10% x $1,380.00 = $138.00$138.00',
    ])
    expect(dialog().getByText('Goes back to the customer').parentElement?.textContent).toContain('$1,242.00')
    await confirmWith('Cancel policy')

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to choose a card' })).toBeTruthy()
    expect(
      screen.getByText(
        'Maple Street Diner asked to cancel this policy. The coverage ended on Oct 1, 2026. Reason: Business closed.',
      ),
    ).toBeTruthy()
    expect(screen.getByText('Refund', { selector: 'p' }).parentElement?.textContent).toBe('Refund$1,242.00')
    expect(api.calls.find((call) => call.path.endsWith('/cancellation'))?.body).toEqual({
      version: 5,
      cancelledOn: '2026-10-01',
      cancelledBy: 'CUSTOMER',
      reason: 'Business closed.',
    })
  })

  it('offers to reload when the policy changed in the meantime', async () => {
    const message = 'This policy changed since you opened it. Please reload.'
    await openPolicy({
      [POLICY]: [json(200, paidPolicy), json(200, correctedPolicy)],
      [PREVIEW]: [json(200, { ...preview, fee: null, result: 'NOTHING', amount: '0.00' })],
      [CANCEL]: [apiError(409, 'POLICY_CHANGED', message)],
    })

    press('Cancel policy')
    fireEvent.click(dialog().getByLabelText('The insurer'))
    await confirmWith('Cancel policy')
    expect((await dialog().findByRole('alert')).textContent).toContain(message)
    press('Reload')

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to pay' })).toBeTruthy()
  })
})

describe('refunding a credit', () => {
  const credit = { amountDue: '0.00', credit: '35.00', inProgress: '0.00', tooSmallToPay: false }

  it('asks for a refund of the whole credit', async () => {
    const refund = aRefund({ amount: '35.00' })
    const api = await openPolicy({
      [POLICY]: [json(200, { ...paidPolicy, account: credit }), json(200, { ...paidPolicy, refunds: [refund] })],
      'POST /api/policies/1/credit-refund': [json(200, { ...paidPolicy, refunds: [refund] })],
    })
    expect(screen.getByRole('heading', { name: 'The customer has a credit' })).toBeTruthy()

    press('Refund credit')
    fireEvent.click(confirmButton('Refund $35.00'))

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to choose a card' })).toBeTruthy()
    expect(api.calls.find((call) => call.path.endsWith('/credit-refund'))?.body).toEqual({ version: 5 })
    expect(screen.getByRole('table', { name: 'Refunds' }).textContent).toContain('Waiting for a card')
  })

  it('starts a new refund after one failed on a cancelled policy, so the customer can choose another card', async () => {
    const failed = aRefund({ status: 'FAILED', completedAt: '2026-12-26T18:06:00Z' })
    const stuck = { ...cancelledPolicy, account: { ...credit, credit: '1242.00' }, refunds: [failed] }
    const waiting = { ...cancelledPolicy, refunds: [aRefund({ id: 2 }), failed] }
    const api = await openPolicy({
      [POLICY]: [json(200, stuck), json(200, waiting)],
      'POST /api/policies/1/credit-refund': [json(200, waiting)],
    })

    press('Refund credit')
    expect(dialog().getByText(/another card than last time/).textContent).not.toContain('next bill')
    fireEvent.click(confirmButton('Refund $1,242.00'))

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to choose a card' })).toBeTruthy()
    expect(api.calls.find((call) => call.path.endsWith('/credit-refund'))?.body).toEqual({ version: 4 })
    expect(screen.queryByRole('button', { name: 'Refund credit' })).toBeNull()
  })
})
