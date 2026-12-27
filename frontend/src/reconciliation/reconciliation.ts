import { queryOptions } from '@tanstack/react-query'
import { fetchUser } from '../api/auth'
import { apiGet, apiPost } from '../api/http'
import { untilAwake } from '../api/untilAwake'

export type Totals = {
  count: number
  ours: string
  stripe: string
  /** Stripe's amount minus ours. */
  difference: string
}

export type ComparedRow = {
  kind: 'PAYMENT' | 'REFUND'
  /** Null for a refund that only Stripe knows. */
  id: number | null
  policyId: number
  policyNumber: string
  customer: string
  date: string
  /** Made while the demo data was loaded. Then the date here is part of the story, not Stripe's. */
  demo: boolean
  stripeId: string | null
  ours: string
  stripe: string
  difference: string
  /** Also false when the amounts are equal, but one side says "On its way" and the other "Refunded". */
  matches: boolean
  ourStatus: string
  stripeStatus: string
}

/** The rows that do not match come first. */
export type Comparison = {
  checkedAt: string
  payments: Totals
  refunds: Totals
  notMatching: number
  rows: ComparedRow[]
}

// The server asks Stripe about every payment before it answers.
const TIME_LIMIT_MS = 90_000

/** Compared each time the page opens, and otherwise only when somebody asks for it. */
export const comparisonQuery = queryOptions({
  queryKey: ['reconciliation'],
  queryFn: async ({ signal }) => {
    // While the server wakes up, only a cheap question is repeated. The comparison itself is asked for once.
    await untilAwake(fetchUser, signal)
    return apiGet<Comparison>('/reconciliation', signal, TIME_LIMIT_MS)
  },
  staleTime: 0,
  gcTime: 0,
  refetchOnWindowFocus: false,
})

/** The server asks Stripe about this one record and saves the answer. Safe to repeat. */
export function checkWithStripe({ kind, id }: ComparedRow): Promise<void> {
  return apiPost('/reconciliation/check', { kind, id })
}

/** Ours and Stripe's id together, because either one can be missing. */
export function rowKey({ kind, id, stripeId }: ComparedRow): string {
  return [kind, id, stripeId].join(' ')
}
