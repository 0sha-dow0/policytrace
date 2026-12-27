import { queryOptions, type QueryClient } from '@tanstack/react-query'
import { ApiError, apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import type { PolicyDocument } from '../documents/documents'
import type { Payment } from '../payments/payments'

export type PolicyStatus =
  | 'AWAITING_SIGNATURE'
  | 'AWAITING_PAYMENT'
  | 'ACTIVE'
  | 'EXPIRED'
  | 'WITHDRAWN'
  | 'CANCELLED'

export type CoverageCode = 'GENERAL_LIABILITY' | 'HIRED_AUTO' | 'LIQUOR_LIABILITY'

export type PolicySummary = {
  id: number
  number: string
  status: PolicyStatus
  customerName: string
  startDate: string
  endDate: string
  amountDue: string
  credit: string
}

export type Coverage = {
  id: number
  code: CoverageCode
  name: string
  annualPrice: string
  status: 'AWAITING_SIGNATURE' | 'CONFIRMED' | 'WITHDRAWN'
  effectiveDate: string
}

/** A line that is not settled yet. A reversal has the opposite amount and the formula of the charge it takes back. */
export type OpenLine = {
  id: number
  /** PREMIUM, REVERSAL, REBILL or another kind of ledger entry. */
  type: string
  coverageName: string
  amount: string
  formula: string
  recordedOn: string
}

export type Policy = {
  id: number
  number: string
  /** Goes up with every change. Sent back with an action, so nobody acts on an old picture. */
  version: number
  status: PolicyStatus
  customer: { id: number; businessName: string; contactEmail: string }
  startDate: string
  endDate: string
  termDays: number
  limitAmount: string
  basePriceFormula: string
  /** The yearly prices of all coverages that are not withdrawn. */
  annualTotal: string
  coverages: Coverage[]
  account: { amountDue: string; credit: string; inProgress: string }
  openLines: OpenLine[]
  documents: PolicyDocument[]
  payments: Payment[]
}

// Everything about policies sits under one key, so one call can mark all of it as out of date.
const ALL = ['policies']

// Money is asked for again each time a page opens or the person returns to the tab.
const ALWAYS_CHECK = 0

export const policyListQuery = queryOptions({
  queryKey: [...ALL, 'list'],
  queryFn: ({ signal }) => untilAwake((attempt) => apiGet<PolicySummary[]>('/policies', attempt), signal),
  staleTime: ALWAYS_CHECK,
})

export function policyQuery(id: number) {
  return queryOptions({
    queryKey: [...ALL, 'policy', id],
    queryFn: ({ signal }) => untilAwake((attempt) => apiGet<Policy>(`/policies/${id}`, attempt), signal),
    staleTime: ALWAYS_CHECK,
  })
}

export function documentsQuery(policyId: number) {
  return queryOptions({
    queryKey: [...ALL, 'documents', policyId],
    queryFn: ({ signal }) =>
      untilAwake(
        (attempt) => apiGet<(PolicyDocument & { content: string })[]>(`/policies/${policyId}/documents`, attempt),
        signal,
      ),
    staleTime: ALWAYS_CHECK,
  })
}

/** After any change: every list and page that shows a policy asks the server again. */
export function refreshPolicies(client: QueryClient): Promise<void> {
  return client.invalidateQueries({ queryKey: ALL })
}

/** Shows the policy page that came back with a change at once, and refreshes everything else. */
export async function showChangedPolicy(client: QueryClient, policy: Policy): Promise<void> {
  const { queryKey } = policyQuery(policy.id)
  // An older answer must not arrive late and overwrite this one.
  await client.cancelQueries({ queryKey })
  client.setQueryData(queryKey, policy)
  void refreshPolicies(client)
}

/**
 * After an action that failed: if the policy is not what the person sees, get the real one. Not for
 * POLICY_CHANGED, where the person decides when to reload.
 */
export function refreshAfterError(client: QueryClient, error: Error): void {
  if (!(error instanceof ApiError && ['POLICY_CHANGED', 'VALIDATION_FAILED'].includes(error.code))) {
    void refreshPolicies(client)
  }
}
