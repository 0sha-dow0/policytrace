import { useEffect } from 'react'
import { queryOptions, useQueryClient, type QueryClient, type QueryKey } from '@tanstack/react-query'
import { ApiError, apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import type { BusinessType } from '../customers/customers'
import type { PolicyDocument } from '../documents/documents'
import type { Payment } from '../payments/payments'
import type { Refund } from '../refunds/refunds'
import type { EntryType, Statement } from '../statement/statement'
import type { Limit } from './quotes'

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
  canCorrectDate: boolean
  /** The document that waits for its signature, if this coverage has its own. */
  documentId: number | null
}

/** A line that is not settled yet. A reversal has the opposite amount and the formula of the charge it takes back. */
export type OpenLine = {
  id: number
  type: EntryType
  /** Null for the early cancellation fee, which belongs to no coverage. */
  coverageName: string | null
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
  /** What the main price is calculated from. Belongs to this policy, whatever the customer's record says now. */
  pricedWith: PriceInputs
  /** The yearly prices of all coverages that are not withdrawn. */
  annualTotal: string
  coverages: Coverage[]
  account: {
    amountDue: string
    credit: string
    inProgress: string
    /** Something is due, but less than a card can pay. */
    tooSmallToPay: boolean
  }
  openLines: OpenLine[]
  documents: PolicyDocument[]
  payments: Payment[]
  /** Newest first. */
  refunds: Refund[]
  /** Null for policies that are not cancelled. */
  cancellation: Cancellation | null
  /** Newest first. The sentences are written by the server, for the customer. */
  corrections: { recordedOn: string; sentence: string }[]
}

export type PriceInputs = { annualSales: string; businessType: BusinessType; limit: Limit }

export type CancelledBy = 'INSURER' | 'CUSTOMER'

export type Cancellation = { cancelledOn: string; cancelledBy: CancelledBy; reason: string }

// Everything about policies sits under one key, so one call can mark all of it as out of date.
const ALL = ['policies']

// Money is asked for again each time a page opens or the person returns to the tab.
const ALWAYS_CHECK = 0

// Someone else can change a policy while it is open here, for example the broker while the customer is
// looking at it. Never asked for while the tab is hidden, because server time is limited.
const LOOK_AGAIN_MS = 15_000

export const policyListQuery = queryOptions({
  queryKey: [...ALL, 'list'],
  queryFn: ({ signal }) => untilAwake((attempt) => apiGet<PolicySummary[]>('/policies', attempt), signal),
  staleTime: ALWAYS_CHECK,
  refetchInterval: LOOK_AGAIN_MS,
})

export function policyQuery(id: number) {
  return queryOptions({
    queryKey: [...ALL, 'policy', id],
    queryFn: ({ signal }) => untilAwake((attempt) => apiGet<Policy>(`/policies/${id}`, attempt), signal),
    staleTime: ALWAYS_CHECK,
    refetchInterval: LOOK_AGAIN_MS,
  })
}

export function statementQuery(policyId: number) {
  return queryOptions({
    queryKey: [...ALL, 'statement', policyId],
    queryFn: ({ signal }) =>
      untilAwake((attempt) => apiGet<Statement>(`/policies/${policyId}/statement`, attempt), signal),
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

/**
 * Asks again for a part of a policy that has its own address, whenever the policy changes. The policy object
 * is a new one only when something in it changed.
 */
export function useFollowPolicy(
  policy: Policy,
  partQuery: (policyId: number) => { queryKey: QueryKey },
  needed = true,
): void {
  const client = useQueryClient()
  useEffect(() => {
    if (needed) {
      void client.invalidateQueries({ queryKey: partQuery(policy.id).queryKey })
    }
  }, [client, needed, partQuery, policy])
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
