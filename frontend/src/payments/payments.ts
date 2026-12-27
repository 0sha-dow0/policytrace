import { queryOptions } from '@tanstack/react-query'
import { postOnceOnly } from '../api/actionKeys'
import { apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import type { PolicyStatus } from '../policies/policies'

export type PaymentStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED' | 'CLOSED'

export type Payment = {
  id: number
  amount: string
  status: PaymentStatus
  createdAt: string
  completedAt: string | null
  cardBrand: string | null
  cardLast4: string | null
  reason: string | null
  /** Made while the demo data was loaded. Only on the policy page. */
  demo?: boolean
}

/** `url` is only there while the payment page is still open. */
export type PaymentCheck = Payment & { policyId: number; policyStatus: PolicyStatus; url?: string | null }

export const paymentStatusWords: Record<PaymentStatus, string> = {
  PENDING: 'Pending',
  SUCCEEDED: 'Successful',
  FAILED: 'Failed',
  CLOSED: 'Closed',
}

/** Opens Stripe's page, or gives the address of the one that is already open. */
export function startPayment(policyId: number): Promise<{ id: number; url: string }> {
  return postOnceOnly(`/policies/${policyId}/payments`)
}

/** While the payment is pending, the server asks Stripe before it answers. */
export function paymentQuery(id: number) {
  return queryOptions({
    queryKey: ['payments', id],
    queryFn: ({ signal }) => untilAwake((attempt) => apiGet<PaymentCheck>(`/payments/${id}`, attempt), signal),
    staleTime: 0,
  })
}

/** Newest first, by when they ended. A payment page can end after a declined card that came later. */
export function inOrder(payments: Payment[]): Payment[] {
  const time = (payment: Payment) => (payment.completedAt ? Date.parse(payment.completedAt) : Infinity)
  return [...payments].sort((a, b) => (time(a) === time(b) ? b.id - a.id : time(b) > time(a) ? 1 : -1))
}

/** Why the latest try did not work, if it did not. A newer try makes older failures uninteresting. */
export function latestFailure(payments: Payment[]): string | null {
  const latest = payments.reduce<Payment | null>((newest, one) => (newest && newest.id > one.id ? newest : one), null)
  return latest?.status === 'FAILED' ? (latest.reason ?? 'The payment did not go through.') : null
}

export function cardText({ cardBrand, cardLast4 }: Pick<Payment, 'cardBrand' | 'cardLast4'>): string | null {
  if (!cardBrand || !cardLast4) {
    return null
  }
  return `${cardBrand.charAt(0).toUpperCase()}${cardBrand.slice(1)} ending in ${cardLast4}`
}
