import type { Customer } from '../customers/customers'
import { isZero } from '../format/money'
import type { PolicyDocument, Signature } from '../documents/documents'
import type { Payment, PaymentCheck } from '../payments/payments'
import type { Policy, PolicySummary } from '../policies/policies'
import type { Quote } from '../policies/quotes'

/** Answers as docs/contracts/m3.md describes them. All made up. */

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
  annualTotal: '9125.00',
  coverages: [
    {
      id: 31,
      code: 'GENERAL_LIABILITY',
      name: 'General liability',
      annualPrice: '7300.00',
      status: 'AWAITING_SIGNATURE',
      effectiveDate: '2026-12-26',
    },
    {
      id: 32,
      code: 'HIRED_AUTO',
      name: 'Hired and non-owned auto',
      annualPrice: '1825.00',
      status: 'AWAITING_SIGNATURE',
      effectiveDate: '2026-12-26',
    },
  ],
  account: { amountDue: '0.00', credit: '0.00', inProgress: '0.00' },
  openLines: [],
  documents: [aDocument()],
  payments: [],
}

export const unpaidPolicy: Policy = {
  ...unsignedPolicy,
  version: 2,
  status: 'AWAITING_PAYMENT',
  coverages: unsignedPolicy.coverages.map((coverage) => ({ ...coverage, status: 'CONFIRMED' })),
  account: { amountDue: '9125.00', credit: '0.00', inProgress: '0.00' },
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
  account: { amountDue: '0.00', credit: '0.00', inProgress: '9125.00' },
  openLines: [],
  payments: [aPayment()],
}

export const activePolicy: Policy = {
  ...unpaidPolicy,
  version: 3,
  status: 'ACTIVE',
  account: { amountDue: '0.00', credit: '0.00', inProgress: '0.00' },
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
      type: 'REVERSAL',
      amount: `-${line.amount}`,
    })),
  ],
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
