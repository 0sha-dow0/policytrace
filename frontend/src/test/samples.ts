import type { Customer } from '../customers/customers'
import { isZero } from '../format/money'
import type { PolicyDocument, Signature } from '../documents/documents'
import type { Payment, PaymentCheck } from '../payments/payments'
import type { Policy, PolicySummary } from '../policies/policies'
import type { Quote } from '../policies/quotes'
import type { Refund } from '../refunds/refunds'
import type { Explanation } from '../explain/explanations'
import type { Statement } from '../statement/statement'

/** Answers as docs/contracts/m3.md and m4-5.md describe them. All made up. */

export const diner: Customer = {
  id: 2,
  businessName: 'Maple Street Diner',
  businessType: 'RESTAURANT',
  annualSales: '500000.00',
  contactEmail: 'owner@maplestreet.example',
}

export const quote: Quote = {
  startDate: '2026-12-26',
  endDate: '2027-12-26',
  termDays: 365,
  limitAmount: '1000000.00',
  basePriceFormula: '$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00',
  coverages: [
    {
      code: 'GENERAL_LIABILITY',
      name: 'General liability',
      annualPrice: '7300.00',
      charge: '7300.00',
      formula: '$7,300.00 x 365 / 365 days = $7,300.00',
    },
  ],
  total: '7300.00',
}

export function aDocument(changes: Partial<Signature> = {}): PolicyDocument {
  return {
    id: 11,
    type: 'POLICY',
    title: 'General liability policy GL-100001',
    coverageName: null,
    signature: { status: 'PENDING', method: 'DOCUSIGN', signedAt: null, ...changes },
  }
}

export const signed = aDocument({ status: 'SIGNED', signedAt: '2026-12-26T18:00:00Z' })

export function aPayment(changes: Partial<Payment> = {}): Payment {
  return {
    id: 21,
    amount: '9125.00',
    status: 'PENDING',
    createdAt: '2026-12-26T18:01:00Z',
    completedAt: null,
    cardBrand: null,
    cardLast4: null,
    reason: null,
    ...changes,
  }
}

export const declinedCard = aPayment({
  id: 22,
  status: 'FAILED',
  createdAt: '2026-12-26T18:02:00Z',
  completedAt: '2026-12-26T18:02:00Z',
  cardBrand: 'visa',
  cardLast4: '0002',
  reason: 'Your card was declined.',
})

export function aPaymentCheck(changes: Partial<PaymentCheck> = {}): PaymentCheck {
  return { ...aPayment(), policyId: 1, policyStatus: 'AWAITING_PAYMENT', ...changes }
}

/** Issued, with one added coverage, and not signed yet. */
export const unsignedPolicy: Policy = {
  id: 1,
  number: 'GL-100001',
  version: 1,
  status: 'AWAITING_SIGNATURE',
  customer: { id: 2, businessName: 'Maple Street Diner', contactEmail: 'owner@maplestreet.example' },
  startDate: '2026-12-26',
  endDate: '2027-12-26',
  termDays: 365,
  limitAmount: '1000000.00',
  basePriceFormula: '$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00',
  pricedWith: { annualSales: '500000.00', businessType: 'RESTAURANT', limit: 'ONE_MILLION' },
  annualTotal: '9125.00',
  coverages: [
    {
      id: 31,
      code: 'GENERAL_LIABILITY',
      name: 'General liability',
      annualPrice: '7300.00',
      status: 'AWAITING_SIGNATURE',
      effectiveDate: '2026-12-26',
      canCorrectDate: false,
      documentId: null,
    },
    {
      id: 32,
      code: 'HIRED_AUTO',
      name: 'Hired and non-owned auto',
      annualPrice: '1825.00',
      status: 'AWAITING_SIGNATURE',
      effectiveDate: '2026-12-26',
      canCorrectDate: false,
      documentId: null,
    },
  ],
  account: { amountDue: '0.00', credit: '0.00', inProgress: '0.00', tooSmallToPay: false },
  openLines: [],
  documents: [aDocument()],
  payments: [],
  refunds: [],
  cancellation: null,
  corrections: [],
}

export const unpaidPolicy: Policy = {
  ...unsignedPolicy,
  version: 2,
  status: 'AWAITING_PAYMENT',
  coverages: unsignedPolicy.coverages.map((coverage) => ({
    ...coverage,
    status: 'CONFIRMED',
    canCorrectDate: coverage.code !== 'GENERAL_LIABILITY',
  })),
  account: { amountDue: '9125.00', credit: '0.00', inProgress: '0.00', tooSmallToPay: false },
  openLines: [
    {
      id: 41,
      type: 'PREMIUM',
      coverageName: 'General liability',
      amount: '7300.00',
      formula: '$7,300.00 x 365 / 365 days = $7,300.00',
      recordedOn: '2026-12-26',
    },
    {
      id: 42,
      type: 'PREMIUM',
      coverageName: 'Hired and non-owned auto',
      amount: '1825.00',
      formula: '$1,825.00 x 365 / 365 days = $1,825.00',
      recordedOn: '2026-12-26',
    },
  ],
  documents: [signed],
}

/** The customer opened Stripe's page and has not finished there. */
export const payingPolicy: Policy = {
  ...unpaidPolicy,
  account: { amountDue: '0.00', credit: '0.00', inProgress: '9125.00', tooSmallToPay: false },
  openLines: [],
  payments: [aPayment()],
}

export const activePolicy: Policy = {
  ...unpaidPolicy,
  version: 3,
  status: 'ACTIVE',
  account: { amountDue: '0.00', credit: '0.00', inProgress: '0.00', tooSmallToPay: false },
  openLines: [],
  payments: [
    aPayment({ status: 'SUCCEEDED', completedAt: '2026-12-26T18:03:00Z', cardBrand: 'visa', cardLast4: '4242' }),
  ],
}

export const withdrawnPolicy: Policy = {
  ...unsignedPolicy,
  version: 2,
  status: 'WITHDRAWN',
  annualTotal: '0.00',
  coverages: unsignedPolicy.coverages.map((coverage) => ({ ...coverage, status: 'WITHDRAWN' })),
  documents: [aDocument({ status: 'CLOSED' })],
}

/** Every charge is taken back by a reversal, and what was signed stays signed. */
export const withdrawnAfterSigning: Policy = {
  ...withdrawnPolicy,
  version: 3,
  documents: [signed],
  openLines: [
    ...unpaidPolicy.openLines,
    ...unpaidPolicy.openLines.map((line) => ({
      ...line,
      id: line.id + 10,
      type: 'REVERSAL' as const,
      amount: `-${line.amount}`,
    })),
  ],
}

const HIRED_AUTO = 'Hired and non-owned auto'

/** The same lines as in `openLines`, as the statement shows them. The balances are given, never added up. */
export function statementOf(policy: Policy, balances: string[]): Statement {
  return {
    lines: policy.openLines.map((line, index) => ({
      kind: 'ENTRY',
      id: line.id,
      date: line.recordedOn,
      type: line.type,
      title: line.coverageName ?? 'Early cancellation fee',
      effectiveDate: policy.startDate,
      amount: line.amount,
      formula: line.formula,
      reversesId: line.type === 'REVERSAL' ? line.id - 10 : null,
      settledBy: null,
      reason: null,
      balance: balances[index]!,
    })),
    balance: balances.at(-1)!,
  }
}

export const correctionSentence =
  `Your ${HIRED_AUTO} coverage started Jun 8, 2026, not Jun 15, 2026. That is 7 more days: $35.00 more.`

/** The debrief: added coverage from Jun 15, 2026, paid, then corrected to one week earlier. */
export const correctedPolicy: Policy = {
  ...activePolicy,
  version: 6,
  startDate: '2026-01-01',
  endDate: '2027-01-01',
  annualTotal: '5475.00',
  basePriceFormula: '$1,000,000.00 / 1,000 x $3.65 x 1.0 = $3,650.00',
  pricedWith: { annualSales: '1000000.00', businessType: 'SHOP', limit: 'ONE_MILLION' },
  coverages: activePolicy.coverages.map((coverage) =>
    coverage.code === 'HIRED_AUTO'
      ? { ...coverage, effectiveDate: '2026-06-08' }
      : { ...coverage, annualPrice: '3650.00', effectiveDate: '2026-01-01' },
  ),
  account: { amountDue: '35.00', credit: '0.00', inProgress: '0.00', tooSmallToPay: false },
  openLines: [
    {
      id: 3,
      type: 'REVERSAL',
      coverageName: HIRED_AUTO,
      amount: '-1000.00',
      formula: '$1,825.00 x 200 / 365 days = $1,000.00',
      recordedOn: '2026-07-06',
    },
    {
      id: 4,
      type: 'REBILL',
      coverageName: HIRED_AUTO,
      amount: '1035.00',
      formula: '$1,825.00 x 207 / 365 days = $1,035.00',
      recordedOn: '2026-07-06',
    },
  ],
  corrections: [{ recordedOn: '2026-07-06', sentence: correctionSentence }],
}

/** Corrected a second time, to two weeks earlier, before the first difference was paid. */
export const correctedTwice: Policy = {
  ...correctedPolicy,
  version: 7,
  account: { ...correctedPolicy.account, amountDue: '70.00' },
  openLines: [
    ...correctedPolicy.openLines,
    { ...correctedPolicy.openLines[1]!, id: 5, type: 'REVERSAL', amount: '-1035.00' },
    {
      id: 6,
      type: 'REBILL',
      coverageName: HIRED_AUTO,
      amount: '1070.00',
      formula: '$1,825.00 x 214 / 365 days = $1,070.00',
      recordedOn: '2026-07-06',
    },
  ],
  corrections: [
    {
      recordedOn: '2026-07-06',
      sentence: `Your ${HIRED_AUTO} coverage started Jun 1, 2026, not Jun 8, 2026. That is 7 more days: $35.00 more.`,
    },
    ...correctedPolicy.corrections,
  ],
}

const payment = {
  kind: 'PAYMENT',
  type: null,
  effectiveDate: null,
  formula: null,
  reversesId: null,
  stripeId: 'pi_made_up',
  demo: true,
} as const

export const correctedStatement: Statement = {
  lines: [
    {
      kind: 'ENTRY',
      id: 1,
      date: '2026-01-01',
      type: 'PREMIUM',
      title: 'General liability',
      effectiveDate: '2026-01-01',
      amount: '3650.00',
      formula: '$3,650.00 x 365 / 365 days = $3,650.00',
      reversesId: null,
      settledBy: { kind: 'PAYMENT', id: 1 },
      reason: null,
      balance: '3650.00',
    },
    {
      ...payment,
      id: 1,
      date: '2026-01-01',
      title: 'Payment, Visa ending in 4242',
      amount: '-3650.00',
      settledBy: null,
      reason: null,
      balance: '0.00',
    },
    {
      kind: 'ENTRY',
      id: 2,
      date: '2026-06-15',
      type: 'ENDORSEMENT',
      title: HIRED_AUTO,
      effectiveDate: '2026-06-15',
      amount: '1000.00',
      formula: '$1,825.00 x 200 / 365 days = $1,000.00',
      reversesId: null,
      settledBy: { kind: 'PAYMENT', id: 2 },
      reason: null,
      balance: '1000.00',
    },
    {
      ...payment,
      id: 2,
      date: '2026-06-15',
      title: 'Payment, Mastercard ending in 4444',
      amount: '-1000.00',
      settledBy: null,
      reason: null,
      balance: '0.00',
    },
    {
      kind: 'ENTRY',
      id: 3,
      date: '2026-07-06',
      type: 'REVERSAL',
      title: HIRED_AUTO,
      effectiveDate: '2026-06-15',
      amount: '-1000.00',
      formula: '$1,825.00 x 200 / 365 days = $1,000.00',
      reversesId: 2,
      settledBy: null,
      reason: null,
      balance: '-1000.00',
    },
    {
      kind: 'ENTRY',
      id: 4,
      date: '2026-07-06',
      type: 'REBILL',
      title: HIRED_AUTO,
      effectiveDate: '2026-06-08',
      amount: '1035.00',
      formula: '$1,825.00 x 207 / 365 days = $1,035.00',
      reversesId: null,
      settledBy: null,
      reason: 'The car was rented a week earlier.',
      balance: '35.00',
    },
  ],
  balance: '35.00',
}

export function aRefund(changes: Partial<Refund> = {}): Refund {
  return {
    id: 1,
    policyId: 1,
    amount: '1242.00',
    status: 'WAITING_FOR_CARD',
    createdAt: '2026-12-26T18:05:00Z',
    completedAt: null,
    parts: [],
    ...changes,
  }
}

/** The customer asked to cancel, and the refund waits for a card. */
export const cancelledPolicy: Policy = {
  ...activePolicy,
  version: 4,
  status: 'CANCELLED',
  startDate: '2026-01-01',
  endDate: '2027-01-01',
  cancellation: { cancelledOn: '2026-10-01', cancelledBy: 'CUSTOMER', reason: 'Business closed.' },
  refunds: [aRefund()],
}

/** Cancelled and refunded, then the added coverage was corrected to a later day. The difference is a new refund. */
export const refundAfterCorrection: Policy = {
  ...cancelledPolicy,
  version: 8,
  refunds: [aRefund({ id: 2, amount: '15.00' })],
  corrections: [
    {
      recordedOn: '2026-12-26',
      sentence: `Your ${HIRED_AUTO} coverage started Jun 18, 2026, not Jun 15, 2026. That is 3 fewer days: $15.00 less.`,
    },
  ],
}

const corrected = {
  kind: 'ENTRY',
  date: '2026-12-26',
  title: HIRED_AUTO,
  effectiveDate: null,
  formula: '$1,825.00 x 200 / 365 days = $1,000.00',
  reversesId: null,
  settledBy: null,
  reason: null,
  balance: '0.00',
} as const

/** Everything before the correction is settled, so it is left out. */
export const refundAfterCorrectionStatement: Statement = {
  lines: [
    { ...corrected, id: 11, type: 'REVERSAL', amount: '-1000.00' },
    { ...corrected, id: 12, type: 'REBILL', amount: '985.00' },
    { ...corrected, id: 13, type: 'REVERSAL', amount: '950.00' },
    { ...corrected, id: 14, type: 'CANCELLATION_CREDIT', amount: '-950.00' },
  ],
  balance: '-15.00',
}

const link = ({ id, title, amount, date }: Statement['lines'][number]) => ({ id, title, amount, recordedOn: date })

/** What the server says about one entry of a statement. */
export function explanationOf({ lines }: Statement, entryId: number, changes: Partial<Explanation> = {}): Explanation {
  const entries = lines.filter((line) => line.kind === 'ENTRY')
  const entry = entries.find(({ id }) => id === entryId)!
  const reverses = entries.find(({ id }) => id === entry.reversesId)
  const reversedBy = entries.find(({ reversesId }) => reversesId === entryId)
  const paidBy = lines.find((line) => line.kind === 'PAYMENT' && line.id === entry.settledBy?.id)
  return {
    id: entry.id,
    type: entry.type,
    title: `${entry.type}: ${entry.title}`,
    amount: entry.amount,
    words: `This is about ${entry.title}.`,
    formula: entry.formula,
    unrounded: `${entry.amount}00000000`,
    effectiveDate: entry.effectiveDate,
    recordedOn: entry.date,
    recordedAt: `${entry.date}T18:00:00Z`,
    who: 'Broker',
    why: entry.reason,
    reverses: reverses ? link(reverses) : null,
    reversedBy: reversedBy ? link(reversedBy) : null,
    settledBy: paidBy
      ? {
          kind: 'PAYMENT',
          id: paidBy.id,
          label: paidBy.title.replace('Payment, ', ''),
          date: paidBy.date,
          amount: paidBy.amount.replace('-', ''),
          stripeId: 'pi_made_up',
          demo: true,
        }
      : null,
    ...changes,
  }
}

/** As in the list, where a payment under way still counts as unpaid. */
export function summaryOf(policy: Policy): PolicySummary {
  const { amountDue, inProgress, credit } = policy.account
  return {
    id: policy.id,
    number: policy.number,
    status: policy.status,
    customerName: policy.customer.businessName,
    startDate: policy.startDate,
    endDate: policy.endDate,
    amountDue: isZero(amountDue) ? inProgress : amountDue,
    credit,
  }
}
